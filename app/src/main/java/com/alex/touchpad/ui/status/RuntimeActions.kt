package com.alex.touchpad.ui.status

import com.alex.touchpad.core.AppContainer
import com.alex.touchpad.service.TouchpadAccessibilityService
import kotlinx.coroutines.delay

/**
 * The only place the new UI starts/stops touch capture. It drives the same state the old
 * "Connect Backend + Enable Touch Capture" button drove (autoConnectEnabled, overlayDesired and the
 * accessibility service's reconcile) so there is exactly one runtime mechanism.
 */
class RuntimeActions(private val container: AppContainer) {

    /** Connects the local ADB backend session (idempotent). */
    suspend fun connectBackend(): Boolean {
        container.autoConnectEnabled.value = true
        return container.sessionManager.isConnected.value || container.sessionManager.connect()
    }

    /** Drops and re-establishes the session; this also clears a latched runtime fault. */
    suspend fun reconnectBackend(): Boolean {
        container.autoConnectEnabled.value = true
        container.overlayDesired.value = false
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_reconnect")
        container.sessionManager.disconnect()
        delay(RECONNECT_SETTLE_MS)
        return container.sessionManager.connect()
    }

    /** Connects (if needed) and enables touch capture for the currently selected operating mode. */
    suspend fun startCapture(): Boolean {
        if (!connectBackend()) {
            return false
        }
        container.overlayDesired.value = true
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_start")
        return true
    }

    /** Stops touch capture. Honours the existing "also disconnect when stopping" setting. */
    fun stopCapture() {
        container.overlayDesired.value = false
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_stop")
        if (container.settingsRepository.stopAlsoDisconnects.value) {
            container.autoConnectEnabled.value = false
            container.sessionManager.disconnect()
        }
    }

    /** Stops capture and disconnects ADB; nothing restarts automatically afterwards. */
    fun emergencyStop() {
        val service = TouchpadAccessibilityService.instance
        if (service != null) {
            service.emergencyStop(reason = "ui_button")
            return
        }
        container.autoConnectEnabled.value = false
        container.overlayDesired.value = false
        container.sessionManager.disconnect()
    }

    private companion object {
        const val RECONNECT_SETTLE_MS = 300L
    }
}
