package com.alex.touchpad.ui

enum class AppTab { HOME, SETUP, SETTINGS }

interface AppNavigator {
    fun showTab(tab: AppTab)

    fun openSettingsCategory(categoryId: String)
}
