package com.alex.touchpad.ui.status

import androidx.annotation.StringRes
import com.alex.touchpad.R

/**
 * The one authoritative, user-facing runtime state. Every status surface on Home (header badge, status card,
 * session card, quick-info rows, warning card, buttons) is rendered from this object so they cannot disagree.
 */
enum class RuntimePhase {
    /** Reading the device state; nothing is known yet. */
    CHECKING,

    /** A mandatory prerequisite is missing; see [RuntimeStatus.issue]. */
    SETUP_REQUIRED,

    /** Nothing is running. Prerequisites are met (the backend may or may not be connected yet). */
    STOPPED,

    /** Start was requested but the backend / overlay is not ready, or the mode is being switched. */
    STARTING,

    /** Overlay attached, backend connected, accessibility running and the attached mode is the selected one. */
    ACTIVE,

    /** Capture was started and the overlay is attached, but a required component stopped working. */
    DEGRADED,

    /** A runtime fault or a backend failure. */
    ERROR,

    /** Stop was requested; the overlay is still being torn down. */
    STOPPING,
}

enum class StatusTone { NEUTRAL, INFO, SUCCESS, WARNING, ERROR }

enum class RuntimeReason {
    NONE,
    CHECKING,
    BLOCKING_ISSUE,
    NOT_CONNECTED,
    CONNECTING,
    ATTACHING_OVERLAY,
    SWITCHING_MODE,
    STOPPING,
    ACCESSIBILITY_STOPPED,
    BACKEND_DISCONNECTED,
    BACKEND_FAILED,
    FAULT,
}

data class RuntimeStatus(
    val phase: RuntimePhase,
    val tone: StatusTone,
    val reason: RuntimeReason,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    /** Appended to the description via %1$s where the string takes an argument (mode name, backend error). */
    val descriptionArg: String? = null,
    /** The failed prerequisite behind SETUP_REQUIRED / DEGRADED / ERROR. */
    val issue: IssueId? = null,
    /** The most useful single action for the user, or null when there is nothing to fix. */
    val fix: IssueFix? = null,
    val showProgress: Boolean = false,
) {
    /** Green is reserved for a state where input capture is really running. */
    val isGreen: Boolean get() = phase == RuntimePhase.ACTIVE
}

/**
 * Derives [RuntimeStatus] from the raw facts. The facts are deliberately kept apart (they are different things):
 * configured (no blocking issue), permission granted (`accessibilityEnabled`), service running
 * (`accessibilityRunning`), backend connected (`adbConnected`), overlay attached (`overlayAttached`),
 * capture requested (`captureDesired`) and which mode is attached (`captureWindowMode`).
 * "Active" requires all of them to agree.
 */
fun SystemStatus.runtimeStatus(uiStarting: Boolean): RuntimeStatus {
    val running = captureDesired || overlayAttached
    val blocking = blockingIssues.firstOrNull()

    if (isFaulted) {
        return RuntimeStatus(
            RuntimePhase.ERROR, StatusTone.ERROR, RuntimeReason.FAULT,
            R.string.state_error, R.string.state_error_fault,
            issue = IssueId.RUNTIME_FAULT, fix = IssueFix.RECONNECT_BACKEND,
        )
    }

    if (!running) {
        return when {
            uiStarting -> RuntimeStatus(
                RuntimePhase.STARTING, StatusTone.INFO, RuntimeReason.CONNECTING,
                R.string.state_starting, R.string.state_connecting_desc, showProgress = true,
            )

            blocking?.id == IssueId.BACKEND_NOT_RUNNING -> RuntimeStatus(
                RuntimePhase.ERROR, StatusTone.ERROR, RuntimeReason.BACKEND_FAILED,
                R.string.state_error, R.string.state_error_backend, descriptionArg = backendError,
                issue = blocking.id, fix = blocking.fixes.firstOrNull(),
            )

            blocking != null -> RuntimeStatus(
                RuntimePhase.SETUP_REQUIRED, StatusTone.WARNING, RuntimeReason.BLOCKING_ISSUE,
                R.string.state_not_configured, blocking.problem,
                issue = blocking.id, fix = blocking.fixes.firstOrNull(),
            )

            !adbConnected && (effectivePaired == null || !backendRunning) -> RuntimeStatus(
                RuntimePhase.CHECKING, StatusTone.NEUTRAL, RuntimeReason.CHECKING,
                R.string.state_checking, R.string.state_checking_desc, showProgress = true,
            )

            adbConnected -> RuntimeStatus(
                RuntimePhase.STOPPED, StatusTone.NEUTRAL, RuntimeReason.NONE,
                R.string.state_stopped, R.string.state_stopped_desc,
            )

            else -> RuntimeStatus(
                RuntimePhase.STOPPED, StatusTone.NEUTRAL, RuntimeReason.NOT_CONNECTED,
                R.string.state_stopped, R.string.state_stopped_not_connected_desc,
                fix = IssueFix.CONNECT_BACKEND,
            )
        }
    }

    // A session exists (capture requested and/or overlay attached).
    if (!captureDesired && overlayAttached) {
        return RuntimeStatus(
            RuntimePhase.STOPPING, StatusTone.INFO, RuntimeReason.STOPPING,
            R.string.state_stopping, R.string.state_stopping_desc, showProgress = true,
        )
    }

    // The service is the thing that attaches the overlay: without it nothing can be active or starting.
    if (!accessibilityOk) {
        val issueId = if (!accessibilityEnabled) IssueId.ACCESSIBILITY_OFF else IssueId.ACCESSIBILITY_NOT_RUNNING
        return RuntimeStatus(
            RuntimePhase.DEGRADED, StatusTone.WARNING, RuntimeReason.ACCESSIBILITY_STOPPED,
            R.string.state_degraded,
            if (!accessibilityEnabled) R.string.issue_a11y_problem else R.string.issue_a11y_idle_problem,
            issue = issueId, fix = IssueFix.OPEN_ACCESSIBILITY,
        )
    }

    if (!overlayAttached) {
        return RuntimeStatus(
            RuntimePhase.STARTING, StatusTone.INFO, RuntimeReason.ATTACHING_OVERLAY,
            R.string.state_starting, R.string.state_attaching_desc, showProgress = true,
        )
    }

    // desired && attached from here on.
    if (captureWindowMode != null && captureWindowMode != windowMode) {
        return RuntimeStatus(
            RuntimePhase.STARTING, StatusTone.INFO, RuntimeReason.SWITCHING_MODE,
            R.string.state_starting, R.string.state_switching_desc, showProgress = true,
        )
    }
    if (!adbConnected) {
        return RuntimeStatus(
            RuntimePhase.DEGRADED, StatusTone.WARNING, RuntimeReason.BACKEND_DISCONNECTED,
            R.string.state_degraded, R.string.issue_disconnected_problem,
            issue = IssueId.BACKEND_DISCONNECTED, fix = IssueFix.CONNECT_BACKEND,
        )
    }
    if (!backendRunning) {
        return RuntimeStatus(
            RuntimePhase.ERROR, StatusTone.ERROR, RuntimeReason.BACKEND_FAILED,
            R.string.state_error, R.string.state_error_backend, descriptionArg = backendError ?: "",
            issue = IssueId.BACKEND_NOT_RUNNING,
        )
    }
    return RuntimeStatus(
        RuntimePhase.ACTIVE, StatusTone.SUCCESS, RuntimeReason.NONE,
        R.string.state_active, R.string.state_active_desc,
    )
}
