package com.alex.touchpad.ui.setup

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alex.touchpad.R
import com.alex.touchpad.TouchpadApplication
import com.alex.touchpad.ui.UiPreferences
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.ui.status.RuntimeActions
import com.alex.touchpad.ui.status.SystemStatus
import com.alex.touchpad.ui.status.SystemStatusMonitor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Result line shown under a setup action (pairing / connect / daemon). */
data class ActionResult(val kind: BadgeKind, val message: String)

data class PairingUiState(
    val inProgress: Boolean = false,
    @StringRes val portError: Int? = null,
    @StringRes val codeError: Int? = null,
    val result: ActionResult? = null,
    /** Bumped after a successful pairing so the UI clears the (now invalid) code field once. */
    val successCounter: Int = 0,
)

data class BackendUiState(
    val connecting: Boolean = false,
    val launchingDaemon: Boolean = false,
    val result: ActionResult? = null,
)

data class SetupUiState(
    val status: SystemStatus,
    val pairing: PairingUiState,
    val backend: BackendUiState,
    val setupCompletedFlag: Boolean,
)

class SetupViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as TouchpadApplication).appContainer
    private val monitor = SystemStatusMonitor(application, container)
    private val actions = RuntimeActions(container)
    private val uiPrefs = UiPreferences(application)

    private val pairing = MutableStateFlow(PairingUiState())
    private val backend = MutableStateFlow(BackendUiState())
    private val completedFlag = MutableStateFlow(uiPrefs.setupCompleted)

    val uiState: StateFlow<SetupUiState> = combine(monitor.observe(), pairing, backend, completedFlag) { status, p, b, flag ->
        SetupUiState(status, p, b, flag)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = SetupUiState(monitor.read(), pairing.value, backend.value, completedFlag.value),
    )

    /** Validates the inputs and, if valid, runs the existing wireless-debugging pairing. */
    fun pair(portText: String, codeText: String) {
        if (pairing.value.inProgress) return
        val validation = SetupValidation.validatePairing(portText, codeText)
        if (validation.portError != null || validation.codeError != null) {
            pairing.update { it.copy(portError = validation.portError, codeError = validation.codeError, result = null) }
            return
        }
        val status = monitor.read()
        if (!status.wirelessDebuggingEnabled) {
            pairing.update {
                it.copy(
                    portError = null,
                    codeError = null,
                    result = ActionResult(BadgeKind.ERROR, getString(R.string.setup_pair_wireless_off)),
                )
            }
            return
        }
        viewModelScope.launch {
            pairing.update { it.copy(inProgress = true, portError = null, codeError = null, result = null) }
            val success = runCatching {
                container.pairWirelessDebugging(host = LOOPBACK_HOST, port = validation.port, code = validation.code)
            }.getOrDefault(false)
            pairing.update {
                if (success) {
                    it.copy(
                        inProgress = false,
                        result = ActionResult(BadgeKind.SUCCESS, getString(R.string.setup_pair_success)),
                        successCounter = it.successCounter + 1,
                    )
                } else {
                    it.copy(
                        inProgress = false,
                        result = ActionResult(BadgeKind.ERROR, getString(R.string.setup_pair_failed)),
                    )
                }
            }
        }
    }

    fun connectBackend() {
        if (backend.value.connecting) return
        viewModelScope.launch {
            backend.update { it.copy(connecting = true, result = null) }
            val ok = runCatching { actions.connectBackend() }.getOrDefault(false)
            backend.update {
                it.copy(
                    connecting = false,
                    result = if (ok) {
                        ActionResult(BadgeKind.SUCCESS, getString(R.string.fix_connect_success))
                    } else {
                        ActionResult(BadgeKind.ERROR, getString(R.string.setup_connect_failed))
                    },
                )
            }
        }
    }

    fun launchDaemon() {
        if (backend.value.launchingDaemon) return
        viewModelScope.launch {
            backend.update { it.copy(launchingDaemon = true, result = null) }
            val message = runCatching { container.launchExperimentalShellDaemon() }
                .getOrElse { getString(R.string.setup_daemon_failed) }
            backend.update {
                it.copy(launchingDaemon = false, result = ActionResult(BadgeKind.INFO, message))
            }
        }
    }

    /** Called by "Continue to Home"; only valid while the live status still satisfies every requirement. */
    fun markSetupComplete(): Boolean {
        if (!monitor.read().setupComplete) return false
        uiPrefs.setupCompleted = true
        completedFlag.value = true
        return true
    }

    private fun getString(res: Int): String = getApplication<Application>().getString(res)

    private companion object {
        const val LOOPBACK_HOST = "127.0.0.1"
    }
}
