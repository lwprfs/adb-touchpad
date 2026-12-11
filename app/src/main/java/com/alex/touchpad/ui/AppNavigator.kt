package com.alex.touchpad.ui

enum class AppTab { HOME, SETUP, SETTINGS }

/** Implemented by [MainActivity]; lets child fragments switch destinations without knowing the host. */
interface AppNavigator {
    fun showTab(tab: AppTab)

    /** Switches to Settings and opens one category (see SettingsCatalog ids). */
    fun openSettingsCategory(categoryId: String)
}
