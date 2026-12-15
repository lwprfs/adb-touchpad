package com.alex.touchpad.ui.status

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.alex.touchpad.backend.ShizukuShell
import com.alex.touchpad.core.AppContainer
import com.alex.touchpad.service.TouchpadAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart

/**
 * Reads the real device/runtime state (nothing is cached across app starts) and publishes a fresh
 * [SystemStatus] whenever any underlying signal changes, plus once per second for the signals that
 * have no change notification (accessibility list, Settings.Global flags, notification permission).
 */
class SystemStatusMonitor(
    context: Context,
    private val container: AppContainer,
) {
    private val appContext = context.applicationContext

    fun read(): SystemStatus {
        val backend = container.localBackendState.value
        val abis = Build.SUPPORTED_ABIS.toList()
        return SystemStatus(
            apiLevel = Build.VERSION.SDK_INT,
            androidRelease = Build.VERSION.RELEASE ?: "?",
            apiSupported = Build.VERSION.SDK_INT >= MIN_SUPPORTED_API,
            abiSupported = abis.contains(REQUIRED_ABI),
            deviceAbis = abis.joinToString(", "),
            developerOptionsEnabled = readGlobalFlag(Settings.Global.DEVELOPMENT_SETTINGS_ENABLED),
            usbDebuggingEnabled = readGlobalFlag(Settings.Global.ADB_ENABLED),
            wirelessDebuggingEnabled = container.wirelessAdbEnabled.value,
            paired = container.wirelessDebuggingPaired.value,
            accessibilityEnabled = isAccessibilityServiceEnabled(),
            accessibilityRunning = TouchpadAccessibilityService.instance != null,
            backendRunning = backend.running,
            backendError = backend.lastError?.takeIf { it.isNotBlank() },
            adbConnected = container.sessionManager.isConnected.value,
            daemonActive = container.shellDaemonActive.value,
            notificationsGranted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED,
            runtimeMode = container.runtimeStateMachine.mode.value,
            captureDesired = container.overlayDesired.value,
            overlayAttached = container.overlayAttached.value,
            captureWindowMode = container.captureWindowMode.value,
            autoConnectEnabled = container.autoConnectEnabled.value,
            windowMode = container.settingsRepository.touchpadWindowModeEnabled.value,
            shizukuMode = ShizukuShell.isEnabled(appContext),
            shizukuReady = ShizukuShell.isReady(),
            shizukuInstalled = ShizukuShell.isInstalled(appContext),
            shizukuRunning = ShizukuShell.isRunning(),
        )
    }

    fun observe(): Flow<SystemStatus> {
        val triggers = listOf<Flow<Unit>>(
            container.wirelessAdbEnabled.map { },
            container.wirelessDebuggingPaired.map { },
            container.sessionManager.isConnected.map { },
            container.shellDaemonActive.map { },
            container.localBackendState.map { },
            container.runtimeStateMachine.mode.map { },
            container.overlayDesired.map { },
            container.overlayAttached.map { },
            container.captureWindowMode.map { },
            container.autoConnectEnabled.map { },
            container.settingsRepository.touchpadWindowModeEnabled.map { },
            ticker(),
        )
        return merge(*triggers.toTypedArray())
            .onStart { emit(Unit) }
            .map { read() }
            .distinctUntilChanged()
            .conflate()
    }

    private fun ticker(): Flow<Unit> = flow {
        while (true) {
            delay(POLL_INTERVAL_MS)
            emit(Unit)
        }
    }

    private fun readGlobalFlag(name: String): Boolean {
        return runCatching { Settings.Global.getInt(appContext.contentResolver, name, 0) == 1 }.getOrDefault(false)
    }

    /**
     * True when the user has switched the service on. Three independent signals are checked because
     * none is reliable on every device: the live service instance (proof it is connected), the
     * secure-settings list (always current, also when granted over ADB or restored after an update),
     * and AccessibilityManager (can be stale or empty on some OEM builds).
     */
    private fun isAccessibilityServiceEnabled(): Boolean {
        if (TouchpadAccessibilityService.instance != null) return true
        return isListedInSecureSettings() || isListedInManager()
    }

    private fun isListedInSecureSettings(): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            appContext.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ).orEmpty()
        if (enabled.isBlank()) return@runCatching false
        val target = ComponentName(appContext, TouchpadAccessibilityService::class.java)
        enabled.split(':').any { entry ->
            val component = ComponentName.unflattenFromString(entry.trim()) ?: return@any false
            component.packageName == target.packageName &&
                normalizedClass(component) == normalizedClass(target)
        }
    }.getOrDefault(false)

    private fun isListedInManager(): Boolean = runCatching {
        val manager = appContext.getSystemService(AccessibilityManager::class.java) ?: return@runCatching false
        val target = ComponentName(appContext, TouchpadAccessibilityService::class.java)
        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).any { info ->
            val serviceInfo = info.resolveInfo?.serviceInfo ?: return@any false
            serviceInfo.packageName == target.packageName &&
                normalizedClass(ComponentName(serviceInfo.packageName, serviceInfo.name)) == normalizedClass(target)
        }
    }.getOrDefault(false)

    /** Settings may store a class as ".service.X" or fully qualified; compare the qualified form. */
    private fun normalizedClass(component: ComponentName): String = component.className.let {
        if (it.startsWith(".")) component.packageName + it else it
    }

    companion object {
        /** Mirrors `minSdk` in app/build.gradle.kts. */
        const val MIN_SUPPORTED_API = 33

        /** The bundled native ADB binary is only shipped for arm64-v8a (see src/main/jniLibs). */
        const val REQUIRED_ABI = "arm64-v8a"
        private const val POLL_INTERVAL_MS = 1000L
    }
}
