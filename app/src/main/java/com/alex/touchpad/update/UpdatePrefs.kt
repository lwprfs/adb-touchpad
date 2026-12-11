package com.alex.touchpad.update

import android.content.Context

enum class UpdateChannel(val label: String) { STABLE("Stable releases"), CI("CI builds (every push)") }

enum class UpdateInstallerType(val label: String) { SYSTEM("Android installer"), SHIZUKU("Shizuku (no prompt)") }

enum class CheckInterval(val label: String, val millis: Long) {
    NEVER("Never", -1L),
    EVERY_LAUNCH("Every app launch", 0L),
    DAILY("Daily", 86_400_000L),
    THREE_DAYS("Every 3 days", 3 * 86_400_000L),
    WEEKLY("Weekly", 7 * 86_400_000L),
}

class UpdatePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    var channel: UpdateChannel
        get() = UpdateChannel.values().firstOrNull { it.name == prefs.getString("channel", null) } ?: UpdateChannel.STABLE
        set(value) = prefs.edit().putString("channel", value.name).apply()

    var installer: UpdateInstallerType
        get() = UpdateInstallerType.values().firstOrNull { it.name == prefs.getString("installer", null) }
            ?: UpdateInstallerType.SYSTEM
        set(value) = prefs.edit().putString("installer", value.name).apply()

    var interval: CheckInterval
        get() = CheckInterval.values().firstOrNull { it.name == prefs.getString("interval", null) } ?: CheckInterval.DAILY
        set(value) = prefs.edit().putString("interval", value.name).apply()

    var lastCheck: Long
        get() = prefs.getLong("last_check", 0L)
        set(value) = prefs.edit().putLong("last_check", value).apply()

    fun isCheckDue(now: Long = System.currentTimeMillis()): Boolean =
        interval != CheckInterval.NEVER && (now - lastCheck >= interval.millis || now < lastCheck)
}
