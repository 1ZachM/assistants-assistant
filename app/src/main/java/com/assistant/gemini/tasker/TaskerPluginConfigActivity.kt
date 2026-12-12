package com.assistant.gemini.tasker

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.assistant.gemini.AssistantApp
import com.assistant.gemini.ui.AssistantTheme

/**
 * Standard Tasker/Locale Action Plugin configuration activity (`EDIT_SETTING`).
 *
 * Registering this activity in `AndroidManifest.xml` allows Tasker to discover Assistant's
 * Assistant directly inside Tasker's Plugin actions AND makes it visible in Tasker integration
 * lists alongside the official `net.dinglisch.android.tasker.PERMISSION_RUN_TASKS` permission.
 */
class TaskerPluginConfigActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as AssistantApp
        val existingBundle = intent.getBundleExtra(EXTRA_BUNDLE)
        val initialMode = existingBundle?.getString(KEY_MODE) ?: MODE_VOICE
        val initialCommand = existingBundle?.getString(KEY_COMMAND).orEmpty()

        setContent {
            var mode by remember { mutableStateOf(initialMode) }
            var commandText by remember { mutableStateOf(initialCommand) }

            AssistantTheme(settings = app.preferences.currentThemeSettings()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(
                            text = "Assistant's Assistant — Tasker Action",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Choose what Assistant's Assistant should do when this Tasker action fires.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = mode == MODE_VOICE,
                                onClick = { mode = MODE_VOICE },
                                label = { Text("Start Voice Mic") }
                            )
                            FilterChip(
                                selected = mode == MODE_COMMAND,
                                onClick = { mode = MODE_COMMAND },
                                label = { Text("Run Command") }
                            )
                        }

                        if (mode == MODE_COMMAND) {
                            OutlinedTextField(
                                value = commandText,
                                onValueChange = { commandText = it },
                                label = { Text("Command to send to AI") },
                                placeholder = { Text("e.g. Navigate home with OsmAnd") },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    val bundle = Bundle().apply {
                                        putString(KEY_MODE, mode)
                                        putString(KEY_COMMAND, commandText.trim())
                                    }
                                    val blurb = if (mode == MODE_COMMAND && commandText.isNotBlank()) {
                                        "Run command: ${commandText.trim().take(60)}"
                                    } else {
                                        "Start Voice Listening"
                                    }
                                    val result = Intent().apply {
                                        putExtra(EXTRA_BUNDLE, bundle)
                                        putExtra(EXTRA_STRING_BLURB, blurb)
                                    }
                                    setResult(Activity.RESULT_OK, result)
                                    finish()
                                }
                            ) {
                                Text("Save Action")
                            }
                            OutlinedButton(
                                onClick = {
                                    setResult(Activity.RESULT_CANCELED)
                                    finish()
                                }
                            ) {
                                Text("Cancel")
                            }
                        }
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_FIRE_SETTING = "com.twofortyfouram.locale.intent.action.FIRE_SETTING"
        const val EXTRA_BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE"
        const val EXTRA_STRING_BLURB = "com.twofortyfouram.locale.intent.extra.BLURB"
        const val KEY_MODE = "assistant_plugin_mode"
        const val KEY_COMMAND = "assistant_plugin_command"
        const val MODE_VOICE = "voice"
        const val MODE_COMMAND = "command"
    }
}
