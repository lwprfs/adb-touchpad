package com.alex.touchpad.ui

import android.content.Context

/**
 * UI-only persistence. Setup completion is a convenience hint for the first screen to show; the real
 * state of the device is always re-validated live (see SystemStatusMonitor), so a stale flag can
 * never hide a broken configuration.
 */
class UiPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var setupCompleted: Boolean
        get() = prefs.getBoolean(KEY_SETUP_COMPLETED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_SETUP_COMPLETED, value).apply()
        }

    private companion object {
        const val PREFS_NAME = "ui_state"
        const val KEY_SETUP_COMPLETED = "setup_completed"
    }
}
