package com.alex.touchpad.ui.status

import androidx.annotation.StringRes
import com.alex.touchpad.R

enum class RuntimePhase {
    CHECKING,

    SETUP_REQUIRED,

    STOPPED,

    STARTING,

    ACTIVE,

    DEGRADED,

    ERROR,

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
    val descriptionArg: String? = null,
    val issue: IssueId? = null,
    val fix: IssueFix? = null,
    val showProgress: Boolean = false,
) {
    val isGreen: Boolean get() = phase == RuntimePhase.ACTIVE
}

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

    if (!captureDesired && overlayAttached) {
        return RuntimeStatus(
            RuntimePhase.STOPPING, StatusTone.INFO, RuntimeReason.STOPPING,
            R.string.state_stopping, R.string.state_stopping_desc, showProgress = true,
        )
    }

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
