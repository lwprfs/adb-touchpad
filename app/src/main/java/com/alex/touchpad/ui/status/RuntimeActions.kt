package com.alex.touchpad.ui.status

import com.alex.touchpad.core.AppContainer
import com.alex.touchpad.service.TouchpadAccessibilityService
import kotlinx.coroutines.delay

class RuntimeActions(private val container: AppContainer) {

    suspend fun connectBackend(): Boolean {
        container.autoConnectEnabled.value = true
        return container.sessionManager.isConnected.value || container.sessionManager.connect()
    }

    suspend fun reconnectBackend(): Boolean {
        container.autoConnectEnabled.value = true
        container.overlayDesired.value = false
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_reconnect")
        container.sessionManager.disconnect()
        delay(RECONNECT_SETTLE_MS)
        return container.sessionManager.connect()
    }

    suspend fun startCapture(): Boolean {
        if (!connectBackend()) {
            return false
        }
        container.overlayDesired.value = true
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_start")
        return true
    }

    fun stopCapture() {
        // An explicit stop must never be undone by the "restore after reconnect" logic.
        container.restoreCaptureWanted.value = false
        container.overlayDesired.value = false
        TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "ui_stop")
        if (container.settingsRepository.stopAlsoDisconnects.value) {
            container.autoConnectEnabled.value = false
            container.sessionManager.disconnect()
        }
    }

    fun emergencyStop() {
        container.restoreCaptureWanted.value = false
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
