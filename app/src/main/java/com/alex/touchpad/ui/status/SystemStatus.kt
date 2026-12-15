package com.alex.touchpad.ui.status

import androidx.annotation.StringRes
import com.alex.touchpad.R
import com.alex.touchpad.core.AppMode

/** The user-facing operating modes. Backed by the existing `touchpadWindowModeEnabled` setting. */
enum class OperatingMode {
    FULLSCREEN,
    TOUCHPAD;

    val isWindowMode: Boolean get() = this == TOUCHPAD

    companion object {
        fun fromWindowMode(windowMode: Boolean): OperatingMode = if (windowMode) TOUCHPAD else FULLSCREEN
    }
}

enum class IssueSeverity {
    /** Must be fixed before touch capture can start. */
    ERROR,

    /** Capture works but something is degraded. */
    WARNING,

    /** Optional recommendation. */
    INFO,
}

/** Concrete things the user (or the app on the user's behalf) can do to resolve an issue. */
enum class IssueFix(@StringRes val labelRes: Int) {
    OPEN_ABOUT_PHONE(R.string.fix_open_about_phone),
    OPEN_DEVELOPER_OPTIONS(R.string.fix_open_developer_options),
    GO_TO_PAIRING(R.string.fix_go_to_pairing),
    OPEN_ACCESSIBILITY(R.string.fix_open_accessibility),
    OPEN_APP_INFO(R.string.fix_open_app_info),
    CONNECT_BACKEND(R.string.fix_connect_backend),
    RECONNECT_BACKEND(R.string.fix_reconnect_backend),
    LAUNCH_DAEMON(R.string.fix_launch_daemon),
    REQUEST_NOTIFICATIONS(R.string.fix_request_notifications),
}

enum class IssueId {
    UNSUPPORTED_API,
    UNSUPPORTED_ABI,
    SHIZUKU_NOT_READY,
    DEVELOPER_OPTIONS_OFF,
    WIRELESS_DEBUGGING_OFF,
    NOT_PAIRED,
    ACCESSIBILITY_OFF,
    ACCESSIBILITY_NOT_RUNNING,
    BACKEND_NOT_RUNNING,
    RUNTIME_FAULT,
    BACKEND_DISCONNECTED,
    DAEMON_INACTIVE,
    NOTIFICATIONS_DENIED,
}

/**
 * One actionable problem. Every text is a string resource so the diagnostics UI can explain
 * what is wrong, why it matters and how to fix it without any generic error text.
 */
data class SetupIssue(
    val id: IssueId,
    val severity: IssueSeverity,
    @StringRes val title: Int,
    @StringRes val problem: Int,
    @StringRes val why: Int,
    @StringRes val howToFix: Int,
    val fixes: List<IssueFix>,
    /** True when Start must not proceed while this issue exists. */
    val blocksStart: Boolean,
    /** True when the user must come back and re-check after fixing it in Android settings. */
    val needsRecheck: Boolean,
)

/** Immutable snapshot of everything the UI needs to know about the device and the runtime. */
data class SystemStatus(
    val apiLevel: Int,
    val androidRelease: String,
    val apiSupported: Boolean,
    val abiSupported: Boolean,
    val deviceAbis: String,
    val developerOptionsEnabled: Boolean,
    val usbDebuggingEnabled: Boolean,
    val wirelessDebuggingEnabled: Boolean,
    /** null while the pairing check has not finished yet. */
    val paired: Boolean?,
    val accessibilityEnabled: Boolean,
    val accessibilityRunning: Boolean,
    val backendRunning: Boolean,
    val backendError: String?,
    val adbConnected: Boolean,
    val daemonActive: Boolean,
    val notificationsGranted: Boolean,
    val runtimeMode: AppMode,
    /** The user (or restore logic) asked for capture to run. */
    val captureDesired: Boolean,
    /** The capture controller really attached its overlay / touch controller. */
    val overlayAttached: Boolean,
    /** Mode the attached capture runs in (true = floating touchpad); null when nothing is attached. */
    val captureWindowMode: Boolean?,
    val autoConnectEnabled: Boolean,
    val windowMode: Boolean,
    val shizukuMode: Boolean = false,
    val shizukuReady: Boolean = false,
    val shizukuInstalled: Boolean = false,
    val shizukuRunning: Boolean = false,
) {
    /** A live ADB session proves pairing, so it wins over the periodic pairing probe. */
    val effectivePaired: Boolean? get() = if (adbConnected) true else paired

    val operatingMode: OperatingMode get() = OperatingMode.fromWindowMode(windowMode)

    /** A capture session exists: requested and/or attached. Drives the Stop button and the mode lock. */
    val captureRequested: Boolean get() = captureDesired || overlayAttached

    /** The mode that is really running if capture is attached, otherwise the selected one. */
    val runningMode: OperatingMode get() = captureWindowMode?.let { OperatingMode.fromWindowMode(it) } ?: operatingMode

    val isFaulted: Boolean get() = runtimeMode == AppMode.FAULT

    val accessibilityOk: Boolean get() = accessibilityEnabled && accessibilityRunning

    val issues: List<SetupIssue> by lazy(LazyThreadSafetyMode.NONE) { computeIssues() }

    val blockingIssues: List<SetupIssue> get() = issues.filter { it.blocksStart }

    /** Issues worth showing in the Home warning card (errors and warnings, not mere recommendations). */
    val attentionIssues: List<SetupIssue> get() = issues.filter { it.severity != IssueSeverity.INFO }

    /** Mandatory requirements satisfied and the backend is actually connected. */
    val setupComplete: Boolean get() = blockingIssues.isEmpty() && adbConnected

    /** Mandatory requirements satisfied (connection not required yet). */
    val requirementsMet: Boolean get() = blockingIssues.isEmpty()

    private fun computeIssues(): List<SetupIssue> {
        val list = ArrayList<SetupIssue>()

        if (!apiSupported) {
            list += SetupIssue(
                IssueId.UNSUPPORTED_API, IssueSeverity.ERROR,
                R.string.issue_api_title, R.string.issue_api_problem, R.string.issue_api_why, R.string.issue_api_fix,
                fixes = emptyList(), blocksStart = true, needsRecheck = false,
            )
        }
        if (!abiSupported) {
            list += SetupIssue(
                IssueId.UNSUPPORTED_ABI, IssueSeverity.ERROR,
                R.string.issue_abi_title, R.string.issue_abi_problem, R.string.issue_abi_why, R.string.issue_abi_fix,
                fixes = emptyList(), blocksStart = true, needsRecheck = false,
            )
        }

        if (shizukuMode && !shizukuReady) {
            list += SetupIssue(
                IssueId.SHIZUKU_NOT_READY, IssueSeverity.ERROR,
                R.string.issue_shizuku_title, R.string.issue_shizuku_problem, R.string.issue_shizuku_why, R.string.issue_shizuku_fix,
                fixes = emptyList(), blocksStart = true, needsRecheck = true,
            )
        }

        // A live ADB session proves wireless debugging works, so these only matter while disconnected.
        if (!shizukuMode && !adbConnected && !wirelessDebuggingEnabled) {
            if (!developerOptionsEnabled) {
                list += SetupIssue(
                    IssueId.DEVELOPER_OPTIONS_OFF, IssueSeverity.ERROR,
                    R.string.issue_devopts_title, R.string.issue_devopts_problem, R.string.issue_devopts_why, R.string.issue_devopts_fix,
                    fixes = listOf(IssueFix.OPEN_ABOUT_PHONE),
                    blocksStart = true, needsRecheck = true,
                )
            } else {
                list += SetupIssue(
                    IssueId.WIRELESS_DEBUGGING_OFF, IssueSeverity.ERROR,
                    R.string.issue_wireless_title, R.string.issue_wireless_problem, R.string.issue_wireless_why, R.string.issue_wireless_fix,
                    fixes = listOf(IssueFix.OPEN_DEVELOPER_OPTIONS),
                    blocksStart = true, needsRecheck = true,
                )
            }
        }

        if (!shizukuMode && !adbConnected && effectivePaired == false && wirelessDebuggingEnabled) {
            list += SetupIssue(
                IssueId.NOT_PAIRED, IssueSeverity.ERROR,
                R.string.issue_pairing_title, R.string.issue_pairing_problem, R.string.issue_pairing_why, R.string.issue_pairing_fix,
                fixes = listOf(IssueFix.GO_TO_PAIRING, IssueFix.OPEN_DEVELOPER_OPTIONS),
                blocksStart = true, needsRecheck = false,
            )
        }

        if (!accessibilityEnabled) {
            list += SetupIssue(
                IssueId.ACCESSIBILITY_OFF, IssueSeverity.ERROR,
                R.string.issue_a11y_title, R.string.issue_a11y_problem, R.string.issue_a11y_why, R.string.issue_a11y_fix,
                fixes = listOf(IssueFix.OPEN_ACCESSIBILITY, IssueFix.OPEN_APP_INFO),
                blocksStart = true, needsRecheck = true,
            )
        } else if (!accessibilityRunning) {
            list += SetupIssue(
                IssueId.ACCESSIBILITY_NOT_RUNNING, IssueSeverity.ERROR,
                R.string.issue_a11y_idle_title, R.string.issue_a11y_idle_problem, R.string.issue_a11y_idle_why, R.string.issue_a11y_idle_fix,
                fixes = listOf(IssueFix.OPEN_ACCESSIBILITY),
                blocksStart = true, needsRecheck = true,
            )
        }

        // While the local server is still starting there is no error yet; only a reported failure is an issue.
        if (!backendRunning && backendError != null) {
            list += SetupIssue(
                IssueId.BACKEND_NOT_RUNNING, IssueSeverity.ERROR,
                R.string.issue_backend_title, R.string.issue_backend_problem, R.string.issue_backend_why, R.string.issue_backend_fix,
                fixes = emptyList(), blocksStart = true, needsRecheck = true,
            )
        }

        if (isFaulted) {
            list += SetupIssue(
                IssueId.RUNTIME_FAULT, IssueSeverity.ERROR,
                R.string.issue_fault_title, R.string.issue_fault_problem, R.string.issue_fault_why, R.string.issue_fault_fix,
                fixes = listOf(IssueFix.RECONNECT_BACKEND),
                blocksStart = true, needsRecheck = false,
            )
        }

        // Only nag about a missing connection when the app is supposed to be connected (auto-connect on).
        // After the user pressed Stop with "also disconnect", Start simply reconnects, so no warning.
        val configurationOk = list.none { it.severity == IssueSeverity.ERROR }
        if (configurationOk && !adbConnected && autoConnectEnabled && effectivePaired == true) {
            list += SetupIssue(
                IssueId.BACKEND_DISCONNECTED, IssueSeverity.WARNING,
                R.string.issue_disconnected_title, R.string.issue_disconnected_problem, R.string.issue_disconnected_why, R.string.issue_disconnected_fix,
                fixes = listOf(IssueFix.CONNECT_BACKEND),
                blocksStart = false, needsRecheck = false,
            )
        }

        if (!daemonActive && wirelessDebuggingEnabled && effectivePaired == true) {
            list += SetupIssue(
                IssueId.DAEMON_INACTIVE, IssueSeverity.WARNING,
                R.string.issue_daemon_title, R.string.issue_daemon_problem, R.string.issue_daemon_why, R.string.issue_daemon_fix,
                fixes = listOf(IssueFix.LAUNCH_DAEMON),
                blocksStart = false, needsRecheck = false,
            )
        }

        if (!notificationsGranted) {
            list += SetupIssue(
                IssueId.NOTIFICATIONS_DENIED, IssueSeverity.INFO,
                R.string.issue_notif_title, R.string.issue_notif_problem, R.string.issue_notif_why, R.string.issue_notif_fix,
                fixes = listOf(IssueFix.REQUEST_NOTIFICATIONS),
                blocksStart = false, needsRecheck = false,
            )
        }
        return list
    }
}
