package com.assistant.gemini.porter

import android.content.Context
import android.content.Intent
import android.net.Uri
import eu.darken.porter.sdk.PermissionState
import eu.darken.porter.sdk.Porter
import eu.darken.porter.sdk.PorterAvailability
import eu.darken.porter.sdk.PorterBackend
import eu.darken.porter.sdk.PorterConnection
import eu.darken.porter.sdk.PorterConnectionLostException
import eu.darken.porter.sdk.PorterConnectionState
import eu.darken.porter.sdk.PorterException
import eu.darken.porter.sdk.PorterSecurityException
import eu.darken.porter.sdk.extras.PorterShellException
import eu.darken.porter.sdk.extras.exec
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

data class PorterUiState(
    val statusLabel: String = "Checking...",
    val detailMessage: String = "Checking Porter / Shizuku availability...",
    val isInstalled: Boolean = false,
    val isConnected: Boolean = false,
    val isGranted: Boolean = false,
    val isPermanentlyDenied: Boolean = false,
    val uid: Int = -1,
    val backendLabel: String = "Porter",
    val managerPackageName: String? = null
) {
    val isReady: Boolean get() = isConnected && isGranted
    val identityLabel: String
        get() = when (uid) {
            0 -> "Root (UID 0)"
            2000 -> "ADB Shell (UID 2000)"
            else -> if (uid >= 0) "UID $uid" else ""
        }
}

data class PorterExecResult(
    val success: Boolean,
    val exitCode: Int,
    val output: String,
    val errors: String,
    val summary: String
)

/**
 * Manages native Porter (and Shizuku-compatible) privileged ADB/root connections via Porter SDK.
 */
class PorterController(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _uiState = MutableStateFlow(PorterUiState())
    val uiState: StateFlow<PorterUiState> = _uiState.asStateFlow()

    init {
        observePorterConnection()
        refreshAvailability()
    }

    private fun observePorterConnection() {
        scope.launch {
            Porter.state.collectLatest { connState ->
                when (connState) {
                    is PorterConnectionState.Connected -> {
                        val connection = connState.connection
                        runCatching { connection.checkPermission() }
                        connection.permission.collectLatest { permState ->
                            applyConnectedState(connection, permState)
                        }
                    }

                    is PorterConnectionState.Incompatible -> {
                        val msg = if (connState.incompatibility.serverTooOld) {
                            "Porter server is too old. Please update Porter."
                        } else {
                            "Porter protocol mismatch. Update Assistant's Assistant to match Porter."
                        }
                        _uiState.value = PorterUiState(
                            statusLabel = "Incompatible",
                            detailMessage = msg,
                            isInstalled = true,
                            isConnected = false,
                            isGranted = false
                        )
                    }

                    PorterConnectionState.Disconnected -> {
                        refreshAvailabilitySuspend()
                    }
                }
            }
        }
    }

    fun refreshAvailability() {
        scope.launch {
            refreshAvailabilitySuspend()
        }
    }

    private suspend fun refreshAvailabilitySuspend() {
        val availability = runCatching { Porter.availability(context) }.getOrNull()
        val currentConn = Porter.connection.value
        if (currentConn != null) {
            val perm = runCatching { currentConn.checkPermission() }.getOrDefault(currentConn.permission.value)
            applyConnectedState(currentConn, perm)
            return
        }

        _uiState.value = when (availability) {
            is PorterAvailability.Connected -> {
                val conn = Porter.connection.value
                if (conn != null) {
                    applyConnectedState(conn, conn.permission.value)
                    return
                }
                PorterUiState(
                    statusLabel = "Connected",
                    detailMessage = "Connected to ${backendDisplay(availability.backend)}.",
                    isInstalled = true,
                    isConnected = true,
                    isGranted = false,
                    backendLabel = backendDisplay(availability.backend),
                    managerPackageName = availability.packageName
                )
            }

            is PorterAvailability.InstalledNotConnected -> PorterUiState(
                statusLabel = "Stopped",
                detailMessage = "${backendDisplay(availability.backend)} is installed (${availability.packageName}) but not running. Open it and start the service.",
                isInstalled = true,
                isConnected = false,
                isGranted = false,
                backendLabel = backendDisplay(availability.backend),
                managerPackageName = availability.packageName
            )

            is PorterAvailability.Incompatible -> PorterUiState(
                statusLabel = "Incompatible",
                detailMessage = if (availability.incompatibility.serverTooOld) {
                    "Installed Porter service is too old. Please update Porter."
                } else {
                    "App needs an updated Porter SDK to talk to this server."
                },
                isInstalled = true,
                isConnected = false,
                isGranted = false,
                managerPackageName = availability.packageName
            )

            is PorterAvailability.InstalledUnrecognized -> PorterUiState(
                statusLabel = "Unrecognized",
                detailMessage = "An unrecognized app (${availability.packageName}) holds the Porter/Shizuku permission.",
                isInstalled = false,
                isConnected = false,
                isGranted = false
            )

            PorterAvailability.NotInstalled, null -> PorterUiState(
                statusLabel = "Not Installed",
                detailMessage = "Install Porter (recommended) or Shizuku for privileged ADB shell & deep app control.",
                isInstalled = false,
                isConnected = false,
                isGranted = false
            )
        }
    }

    private fun applyConnectedState(connection: PorterConnection, permState: PermissionState) {
        val backendName = backendDisplay(connection.backend)
        val granted = permState is PermissionState.Granted
        val permDenied = permState is PermissionState.Denied && permState.permanentlyDenied
        val uid = connection.uid
        val idLabel = when (uid) {
            0 -> "Root (UID 0)"
            2000 -> "ADB Shell (UID 2000)"
            else -> "UID $uid"
        }

        _uiState.value = PorterUiState(
            statusLabel = when {
                granted -> "Ready ($idLabel)"
                permDenied -> "Denied"
                else -> "Needs Approval"
            },
            detailMessage = when {
                granted -> "Connected to $backendName as $idLabel."
                permDenied -> "Permission permanently denied in $backendName. Open $backendName to allow Assistant's Assistant."
                else -> "$backendName is running ($idLabel). Tap 'Request Permission' to grant access."
            },
            isInstalled = true,
            isConnected = true,
            isGranted = granted,
            isPermanentlyDenied = permDenied,
            uid = uid,
            backendLabel = backendName,
            managerPackageName = _uiState.value.managerPackageName
        )
    }

    suspend fun requestPermission(): String {
        val connection = Porter.connection.value
            ?: run {
                refreshAvailabilitySuspend()
                return "Porter service is not running. Open Porter and start the service first."
            }

        return try {
            var state = connection.checkPermission()
            if (state is PermissionState.Denied) {
                if (state.permanentlyDenied) {
                    applyConnectedState(connection, state)
                    return "Permission was permanently denied. Open Porter to grant access manually."
                }
                state = connection.requestPermission()
            }
            applyConnectedState(connection, state)
            if (state is PermissionState.Granted) {
                "Porter permission granted!"
            } else {
                "Porter permission was not granted."
            }
        } catch (e: PorterConnectionLostException) {
            refreshAvailabilitySuspend()
            "Porter restarted during permission request. Try again."
        } catch (e: PorterException) {
            "Porter permission request failed: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    suspend fun execShell(command: String, timeoutMs: Long = 15_000L): PorterExecResult {
        val connection = Porter.connection.value
            ?: return PorterExecResult(
                success = false,
                exitCode = -1,
                output = "",
                errors = "Porter is not connected.",
                summary = "Porter service is not running. Start Porter first."
            )

        return try {
            val perm = connection.checkPermission()
            if (perm !is PermissionState.Granted) {
                applyConnectedState(connection, perm)
                return PorterExecResult(
                    success = false,
                    exitCode = -1,
                    output = "",
                    errors = "Porter permission not granted.",
                    summary = "Porter permission is required. Grant it in Settings → Porter."
                )
            }

            val result = withTimeout(timeoutMs) {
                connection.exec("sh", "-c", command)
            }
            val out = result.output.trim()
            val err = result.errors.trim()
            val ok = result.exitCode == 0
            val summary = when {
                ok && out.isNotEmpty() -> out.take(300)
                ok -> "Command succeeded."
                err.isNotEmpty() -> "Command failed (exit ${result.exitCode}): ${err.take(200)}"
                else -> "Command failed with exit code ${result.exitCode}."
            }
            PorterExecResult(
                success = ok,
                exitCode = result.exitCode,
                output = out,
                errors = err,
                summary = summary
            )
        } catch (e: PorterSecurityException) {
            com.assistant.gemini.diagnostics.AppLogger.error("Porter", "Permission refused by Porter.", e)
            refreshAvailabilitySuspend()
            PorterExecResult(
                success = false,
                exitCode = -1,
                output = "",
                errors = e.message.orEmpty(),
                summary = "Porter refused permission. Re-approve Assistant's Assistant in Porter."
            )
        } catch (e: PorterShellException) {
            com.assistant.gemini.diagnostics.AppLogger.error("Porter", "Porter shell exception: ${e.message}", e)
            PorterExecResult(
                success = false,
                exitCode = -1,
                output = "",
                errors = e.message.orEmpty(),
                summary = "Porter shell error: ${e.message ?: e.javaClass.simpleName}"
            )
        } catch (e: PorterException) {
            com.assistant.gemini.diagnostics.AppLogger.error("Porter", "Porter connection exception: ${e.message}", e)
            refreshAvailabilitySuspend()
            PorterExecResult(
                success = false,
                exitCode = -1,
                output = "",
                errors = e.message.orEmpty(),
                summary = "Porter connection error: ${e.message ?: e.javaClass.simpleName}"
            )
        } catch (e: Exception) {
            com.assistant.gemini.diagnostics.AppLogger.error("Porter", "Unexpected Porter command failure.", e)
            PorterExecResult(
                success = false,
                exitCode = -1,
                output = "",
                errors = e.message.orEmpty(),
                summary = "Porter command failed: ${e.message ?: e.javaClass.simpleName}"
            )
        }
    }

    suspend fun enableSelfAccessibility(): PorterExecResult {
        val component = "${context.packageName}/com.assistant.gemini.accessibility.AssistantAccessibilityService"
        val cmd = PorterCommandBuilder.buildEnableAccessibilityCommand(component)
        return execShell(cmd)
    }

    suspend fun grantTaskerPermission(): PorterExecResult {
        val perm = com.assistant.gemini.tasker.TaskerIntentBuilder.PERMISSION_RUN_TASKS
        val cmd = "pm grant ${context.packageName} $perm"
        return execShell(cmd)
    }

    fun openManagerApp(): Boolean {
        val pkg = _uiState.value.managerPackageName
            ?: listOf("eu.darken.porter", "moe.shizuku.privileged.api").firstOrNull { candidate ->
                runCatching { context.packageManager.getPackageInfo(candidate, 0) }.isSuccess
            }
        val launch = pkg?.let { context.packageManager.getLaunchIntentForPackage(it) } ?: return false
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return runCatching {
            context.startActivity(launch)
            true
        }.getOrDefault(false)
    }

    fun openPorterOrSetupPage() {
        if (!openManagerApp()) {
            val web = Intent(Intent.ACTION_VIEW, Uri.parse("https://porter.darken.eu/setup")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { context.startActivity(web) }
        }
    }

    private fun backendDisplay(backend: PorterBackend): String = when (backend) {
        PorterBackend.PORTER -> "Porter"
        PorterBackend.SHIZUKU -> "Shizuku"
    }
}
