package com.alex.touchpad.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import com.alex.touchpad.core.AppLog as Log
import com.alex.touchpad.settings.SettingsRepository

/**
 * Keeps the accessibility permission "given once".
 *
 * Android drops an accessibility service into the "Not working" state (or removes it from the
 * enabled list) when the app process crashes or is force-stopped by the system / battery
 * manager. Normal apps can only fix that by asking the user to switch the service off and on
 * in Settings again.
 *
 * If WRITE_SECURE_SETTINGS has been granted (the app grants it to itself through the paired
 * wireless-debugging / Shizuku shell, or once manually with
 * `adb shell pm grant com.alex.touchpad android.permission.WRITE_SECURE_SETTINGS`)
 * this helper re-enables the service silently.
 *
 * It never enables a service the user switched off on purpose: [onServiceUnbound] clears the
 * "wanted" flag when the service disappears from the enabled list while the app is alive.
 */
object AccessibilityKeeper {
    private const val TAG = "AccessibilityKeeper"
    private const val PREFS = "accessibility_keeper"
    private const val KEY_WANTED = "service_wanted"
    private const val REBIND_GAP_MS = 400L

    fun hasSecureSettingsPermission(context: Context): Boolean =
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED

    fun onServiceConnected(context: Context) {
        prefs(context).edit().putBoolean(KEY_WANTED, true).apply()
    }

    /** Called from the service's onUnbind. A clean unbind with the entry gone = user turned it off. */
    fun onServiceUnbound(context: Context) {
        if (!isListed(context)) {
            prefs(context).edit().putBoolean(KEY_WANTED, false).apply()
        }
    }

    fun isListed(context: Context): Boolean = runCatching {
        enabledEntries(context).any { sameComponent(context, it) }
    }.getOrDefault(false)

    /** Runs [ensureEnabled] on a background thread (safe to call from UI / receivers). */
    fun ensureEnabledAsync(context: Context, settings: SettingsRepository, reason: String, onDone: (() -> Unit)? = null) {
        val appContext = context.applicationContext
        Thread {
            try {
                ensureEnabled(appContext, settings, reason)
            } finally {
                onDone?.invoke()
            }
        }.start()
    }

    /** Blocking. Returns true when the service is (or should shortly be) bound. */
    fun ensureEnabled(context: Context, settings: SettingsRepository, reason: String): Boolean {
        if (!settings.accessibilityAutoRestoreEnabled.value) return false
        if (!hasSecureSettingsPermission(context)) return false
        if (TouchpadAccessibilityService.instance != null) return true

        val listed = isListed(context)
        val wanted = prefs(context).getBoolean(KEY_WANTED, false)
        if (!listed && !wanted) return false

        return runCatching {
            val resolver = context.contentResolver
            val component = ComponentName(context, TouchpadAccessibilityService::class.java).flattenToString()
            val others = enabledEntries(context).filterNot { sameComponent(context, it) }
            if (listed) {
                // Listed but not running = Android's "Not working" state. Rewriting the list
                // (off, short pause, on) is what the manual off/on toggle does.
                Settings.Secure.putString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, others.joinToString(":"))
                Thread.sleep(REBIND_GAP_MS)
            }
            Settings.Secure.putString(
                resolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                (others + component).joinToString(":"),
            )
            Settings.Secure.putInt(resolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            Log.i(TAG, "Accessibility service re-enabled reason=$reason listed=$listed")
            true
        }.getOrElse { error ->
            Log.w(TAG, "Failed to re-enable accessibility service reason=$reason", error)
            false
        }
    }

    private fun enabledEntries(context: Context): List<String> =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            .orEmpty()
            .split(':')
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    private fun sameComponent(context: Context, entry: String): Boolean {
        val component = ComponentName.unflattenFromString(entry) ?: return false
        return component.packageName == context.packageName &&
            component.className.let { if (it.startsWith(".")) context.packageName + it else it } ==
            TouchpadAccessibilityService::class.java.name
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
