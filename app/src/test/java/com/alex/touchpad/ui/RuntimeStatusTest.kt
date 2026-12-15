package com.alex.touchpad.ui

import com.alex.touchpad.core.AppMode
import com.alex.touchpad.ui.status.IssueFix
import com.alex.touchpad.ui.status.IssueId
import com.alex.touchpad.ui.status.RuntimePhase
import com.alex.touchpad.ui.status.RuntimeReason
import com.alex.touchpad.ui.status.StatusTone
import com.alex.touchpad.ui.status.SystemStatus
import com.alex.touchpad.ui.status.runtimeStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RuntimeStatusTest {

    /** A healthy, stopped, connected device in Touchpad (window) mode. */
    private fun status(
        accessibilityEnabled: Boolean = true,
        accessibilityRunning: Boolean = true,
        backendRunning: Boolean = true,
        backendError: String? = null,
        adbConnected: Boolean = true,
        paired: Boolean? = true,
        wireless: Boolean = true,
        desired: Boolean = false,
        attached: Boolean = false,
        attachedWindowMode: Boolean? = null,
        windowMode: Boolean = true,
        mode: AppMode = AppMode.ARMED,
    ) = SystemStatus(
        apiLevel = 34, androidRelease = "14", apiSupported = true, abiSupported = true, deviceAbis = "arm64-v8a",
        developerOptionsEnabled = true, usbDebuggingEnabled = false, wirelessDebuggingEnabled = wireless,
        paired = paired, accessibilityEnabled = accessibilityEnabled, accessibilityRunning = accessibilityRunning,
        backendRunning = backendRunning, backendError = backendError, adbConnected = adbConnected,
        daemonActive = true, notificationsGranted = true, runtimeMode = mode,
        captureDesired = desired, overlayAttached = attached, captureWindowMode = attachedWindowMode,
        autoConnectEnabled = true, windowMode = windowMode,
    )

    private fun running(windowMode: Boolean = true, attachedMode: Boolean? = windowMode) =
        status(desired = true, attached = true, attachedWindowMode = attachedMode, windowMode = windowMode, mode = AppMode.ACTIVE)

    @Test
    fun configuredButStopped_isNeutralStopped_notGreen() {
        val r = status().runtimeStatus(false)
        assertEquals(RuntimePhase.STOPPED, r.phase)
        assertEquals(StatusTone.NEUTRAL, r.tone)
        assertFalse(r.isGreen)
    }

    @Test
    fun configuredButStoppedAndDisconnected_offersConnect() {
        val r = status(adbConnected = false).runtimeStatus(false)
        assertEquals(RuntimePhase.STOPPED, r.phase)
        assertEquals(RuntimeReason.NOT_CONNECTED, r.reason)
        assertEquals(IssueFix.CONNECT_BACKEND, r.fix)
    }

    @Test
    fun accessibilityPermissionMissing_isSetupRequired_withDirectFix() {
        val r = status(accessibilityEnabled = false, accessibilityRunning = false).runtimeStatus(false)
        assertEquals(RuntimePhase.SETUP_REQUIRED, r.phase)
        assertEquals(StatusTone.WARNING, r.tone)
        assertEquals(IssueId.ACCESSIBILITY_OFF, r.issue)
        assertEquals(IssueFix.OPEN_ACCESSIBILITY, r.fix)
    }

    @Test
    fun accessibilityEnabledButNotRunning_isSetupRequired() {
        val r = status(accessibilityRunning = false).runtimeStatus(false)
        assertEquals(RuntimePhase.SETUP_REQUIRED, r.phase)
        assertEquals(IssueId.ACCESSIBILITY_NOT_RUNNING, r.issue)
    }

    @Test
    fun wirelessDebuggingOff_isSetupRequired_notActive() {
        val r = status(adbConnected = false, wireless = false).runtimeStatus(false)
        assertEquals(RuntimePhase.SETUP_REQUIRED, r.phase)
        assertEquals(IssueFix.OPEN_DEVELOPER_OPTIONS, r.fix)
    }

    @Test
    fun runningSessionWhoseServiceDied_isDegraded_notStartingForever() {
        val r = running().copy(accessibilityRunning = false, overlayAttached = false).runtimeStatus(false)
        assertEquals(RuntimePhase.DEGRADED, r.phase)
        assertEquals(RuntimeReason.ACCESSIBILITY_STOPPED, r.reason)
        assertEquals(IssueFix.OPEN_ACCESSIBILITY, r.fix)
    }

    @Test
    fun accessibilityEnabledBackendDisconnected_whileRunning_isDegraded() {
        val r = running().copy(adbConnected = false).runtimeStatus(false)
        assertEquals(RuntimePhase.DEGRADED, r.phase)
        assertEquals(StatusTone.WARNING, r.tone)
        assertEquals(RuntimeReason.BACKEND_DISCONNECTED, r.reason)
        assertEquals(IssueFix.CONNECT_BACKEND, r.fix)
        assertFalse(r.isGreen)
    }

    @Test
    fun backendConnectedButOverlayNotAttached_isStarting_neverActive() {
        val r = status(desired = true, attached = false).runtimeStatus(false)
        assertEquals(RuntimePhase.STARTING, r.phase)
        assertEquals(RuntimeReason.ATTACHING_OVERLAY, r.reason)
        assertNotEquals(RuntimePhase.ACTIVE, r.phase)
        assertTrue(r.showProgress)
    }

    @Test
    fun startingVersusActive() {
        assertEquals(RuntimePhase.STARTING, status().runtimeStatus(uiStarting = true).phase)
        assertEquals(RuntimePhase.ACTIVE, running().runtimeStatus(false).phase)
        assertTrue(running().runtimeStatus(false).isGreen)
    }

    @Test
    fun stoppingVersusStopped() {
        val stopping = status(desired = false, attached = true, attachedWindowMode = true).runtimeStatus(false)
        assertEquals(RuntimePhase.STOPPING, stopping.phase)
        assertEquals(StatusTone.INFO, stopping.tone)
        assertEquals(RuntimePhase.STOPPED, status().runtimeStatus(false).phase)
    }

    @Test
    fun runtimeFault_isError_evenWhileRunning() {
        assertEquals(RuntimePhase.ERROR, status(mode = AppMode.FAULT).runtimeStatus(false).phase)
        val r = running().copy(runtimeMode = AppMode.FAULT).runtimeStatus(false)
        assertEquals(RuntimePhase.ERROR, r.phase)
        assertEquals(IssueFix.RECONNECT_BACKEND, r.fix)
    }

    @Test
    fun backendFailedToStart_isError_withReason() {
        val r = status(backendRunning = false, backendError = "bind failed", adbConnected = false).runtimeStatus(false)
        assertEquals(RuntimePhase.ERROR, r.phase)
        assertEquals("bind failed", r.descriptionArg)
    }

    @Test
    fun modeChangedWhileServiceRunning_isStartingUntilNewModeAttached() {
        // Attached as fullscreen, user selected touchpad: not active until the service re-attached in the new mode.
        val switching = running(windowMode = true, attachedMode = false).runtimeStatus(false)
        assertEquals(RuntimePhase.STARTING, switching.phase)
        assertEquals(RuntimeReason.SWITCHING_MODE, switching.reason)
        assertEquals(RuntimePhase.ACTIVE, running(windowMode = true, attachedMode = true).runtimeStatus(false).phase)
    }

    @Test
    fun runningMode_followsWhatIsAttached_notTheSelection() {
        val s = running(windowMode = true, attachedMode = false)
        assertTrue(s.runningMode.name == "FULLSCREEN" && s.operatingMode.name == "TOUCHPAD")
    }

    @Test
    fun greenActiveOnlyWhenEveryConditionHolds() {
        val bools = listOf(false, true)
        for (desired in bools) for (attached in bools) for (a11yEnabled in bools) for (a11yRunning in bools)
            for (backend in bools) for (adb in bools) for (fault in bools) for (modeOk in bools) for (uiStarting in bools) {
                val s = status(
                    accessibilityEnabled = a11yEnabled, accessibilityRunning = a11yRunning,
                    backendRunning = backend, adbConnected = adb, desired = desired, attached = attached,
                    attachedWindowMode = if (attached) modeOk else null, windowMode = true,
                    mode = if (fault) AppMode.FAULT else AppMode.ARMED,
                )
                val r = s.runtimeStatus(uiStarting)
                val allTrue = desired && attached && a11yEnabled && a11yRunning && backend && adb && !fault && modeOk
                assertEquals("combo $s", allTrue, r.phase == RuntimePhase.ACTIVE)
                assertEquals(allTrue, r.isGreen)
                assertEquals(allTrue, r.tone == StatusTone.SUCCESS)
            }
    }
}
