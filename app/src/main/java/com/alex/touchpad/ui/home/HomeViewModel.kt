package com.alex.touchpad.ui.home

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.alex.touchpad.R
import com.alex.touchpad.TouchpadApplication
import com.alex.touchpad.settings.EdgeZones
import com.alex.touchpad.ui.status.OperatingMode
import com.alex.touchpad.ui.status.RuntimeStatus
import com.alex.touchpad.ui.status.runtimeStatus
import com.alex.touchpad.ui.status.RuntimeActions
import com.alex.touchpad.ui.status.SystemStatus
import com.alex.touchpad.ui.status.SystemStatusMonitor
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TouchpadSummary(
    val widthPercent: Int,
    val heightPercent: Int,
    val opacityPercent: Int,
    val navBarEnabled: Boolean,
    val keepEdgesEnabled: Boolean,
    val zonesPortrait: EdgeZones,
)

data class HomeUiState(
    val status: SystemStatus,
    val starting: Boolean,
    val summary: TouchpadSummary,
) {
    /** The single derived status every Home surface renders from. */
    val runtime: RuntimeStatus get() = status.runtimeStatus(starting)

    /** The selected mode (what the user picked); [runningMode] is what is really attached. */
    val mode: OperatingMode get() = status.operatingMode
    val runningMode: OperatingMode get() = status.runningMode

    /** A capture session exists (requested and/or attached): Stop is offered and the mode is locked. */
    val captureActive: Boolean get() = status.captureRequested
}

sealed interface HomeEvent {
    /** Start was pressed but mandatory requirements are missing: show the diagnostics. */
    data object ShowDiagnostics : HomeEvent

    data class Message(@StringRes val resId: Int) : HomeEvent
}

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as TouchpadApplication).appContainer
    private val monitor = SystemStatusMonitor(application, container)
    private val actions = RuntimeActions(container)
    private val repo = container.settingsRepository
    private val starting = MutableStateFlow(false)

    private val events = Channel<HomeEvent>(Channel.BUFFERED)
    val eventFlow: Flow<HomeEvent> = events.receiveAsFlow()

    private val summaryFlow: Flow<TouchpadSummary> = combine(
        combine(repo.windowWidthPercent, repo.windowHeightPercent, repo.windowOpacityPercent) { w, h, o -> Triple(w, h, o) },
        combine(repo.navBarEnabled, repo.keepEdgesEnabled, repo.keepZonesPortrait) { nav, keep, zones -> Triple(nav, keep, zones) },
    ) { size, other ->
        TouchpadSummary(
            widthPercent = size.first,
            heightPercent = size.second,
            opacityPercent = size.third,
            navBarEnabled = other.first,
            keepEdgesEnabled = other.second,
            zonesPortrait = other.third,
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        monitor.observe(),
        starting,
        summaryFlow,
    ) { status, isStarting, summary ->
        HomeUiState(status = status, starting = isStarting, summary = summary)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = HomeUiState(
            status = monitor.read(),
            starting = false,
            summary = TouchpadSummary(
                widthPercent = repo.windowWidthPercent.value,
                heightPercent = repo.windowHeightPercent.value,
                opacityPercent = repo.windowOpacityPercent.value,
                navBarEnabled = repo.navBarEnabled.value,
                keepEdgesEnabled = repo.keepEdgesEnabled.value,
                zonesPortrait = repo.keepZonesPortrait.value,
            ),
        ),
    )

    /** Switches between fullscreen mouse and floating touchpad. The accessibility service reacts to the setting. */
    fun selectMode(mode: OperatingMode) {
        if (uiState.value.captureActive) {
            return
        }
        repo.setTouchpadWindowModeEnabled(mode.isWindowMode)
    }

    fun onPrimaryAction() {
        val state = uiState.value
        if (state.captureActive) {
            actions.stopCapture()
            return
        }
        if (starting.value) {
            return
        }
        // Re-read at press time: the displayed state may be up to a second old.
        if (monitor.read().blockingIssues.isNotEmpty()) {
            events.trySend(HomeEvent.ShowDiagnostics)
            return
        }
        viewModelScope.launch {
            starting.value = true
            try {
                if (!actions.startCapture()) {
                    events.trySend(HomeEvent.Message(R.string.home_start_connect_failed))
                }
            } finally {
                starting.value = false
            }
        }
    }

    fun emergencyStop() {
        actions.emergencyStop()
    }

    fun resetWindowPosition() {
        repo.setWindowPosition(-1, -1)
        events.trySend(HomeEvent.Message(R.string.home_pad_position_reset))
    }
}
