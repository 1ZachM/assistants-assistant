package com.assistant.gemini

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.assistant.gemini.ui.AssistantRootScreen
import com.assistant.gemini.ui.AssistantTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private lateinit var app: AssistantApp
    private val hasMicPermission = MutableStateFlow(false)
    private val hasLocationPermission = MutableStateFlow(false)
    private var listenAfterMicGrant = false

    private val recordAudioPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasMicPermission.value = granted
        if (granted && listenAfterMicGrant) {
            listenAfterMicGrant = false
            startVoiceCapture()
        } else {
            listenAfterMicGrant = false
        }
    }

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasLocationPermission.value = results.values.any { it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        app = application as AssistantApp
        refreshPermissionStates()

        setContent {
            val micGranted by hasMicPermission.collectAsState()
            val locGranted by hasLocationPermission.collectAsState()

            AssistantTheme {
                AssistantRootScreen(
                    app = app,
                    hasMicPermission = micGranted,
                    hasLocationPermission = locGranted,
                    onRequestMicPermissionOnly = {
                        listenAfterMicGrant = false
                        recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    },
                    onRequestMicAndListen = { ensureAudioPermissionAndListen() },
                    onStopListening = { app.speechManager.stopListening() },
                    onRequestLocationPermission = {
                        locationPermissionLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                Manifest.permission.ACCESS_FINE_LOCATION
                            )
                        )
                    }
                )
            }
        }

        if (intent?.action == Intent.ACTION_ASSIST && app.preferences.onboardingCompleted) {
            ensureAudioPermissionAndListen()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStates()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_ASSIST) {
            ensureAudioPermissionAndListen()
        }
    }

    private fun refreshPermissionStates() {
        hasMicPermission.value = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val fine = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        hasLocationPermission.value = fine || coarse
    }

    private fun ensureAudioPermissionAndListen() {
        refreshPermissionStates()
        if (hasMicPermission.value) {
            startVoiceCapture()
        } else {
            listenAfterMicGrant = true
            recordAudioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    private fun startVoiceCapture() {
        app.speechManager.startListening(
            onResult = { transcript ->
                lifecycleScope.launch {
                    val shouldReopenMic = app.orchestrator.handleUserInput(transcript)
                    if (shouldReopenMic) {
                        ensureAudioPermissionAndListen()
                    }
                }
            },
            onError = { /* Error is surfaced via SpeechRecognizerManager.state */ }
        )
    }
}
