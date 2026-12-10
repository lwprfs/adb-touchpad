package com.alex.touchpad.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.alex.touchpad.R

enum class NavCategory(@StringRes val labelRes: Int) {
    NAVIGATION(R.string.nav_category_navigation),
    MEDIA(R.string.nav_category_media),
    SYSTEM(R.string.nav_category_system),
}

/** Buttons shown in the bottom bar of the floating touchpad window. */
enum class NavAction(
    val category: NavCategory,
    @DrawableRes val iconRes: Int,
    @StringRes val labelRes: Int,
) {
    BACK(NavCategory.NAVIGATION, R.drawable.ic_nav_back, R.string.nav_action_back),
    HOME(NavCategory.NAVIGATION, R.drawable.ic_nav_home, R.string.nav_action_home),
    RECENTS(NavCategory.NAVIGATION, R.drawable.ic_nav_recents, R.string.nav_action_recents),
    NOTIFICATIONS(NavCategory.NAVIGATION, R.drawable.ic_nav_notifications, R.string.nav_action_notifications),
    QUICK_SETTINGS(NavCategory.NAVIGATION, R.drawable.ic_nav_quick_settings, R.string.nav_action_quick_settings),

    VOLUME_DOWN(NavCategory.MEDIA, R.drawable.ic_media_volume_down, R.string.nav_action_volume_down),
    VOLUME_UP(NavCategory.MEDIA, R.drawable.ic_media_volume_up, R.string.nav_action_volume_up),
    MUTE(NavCategory.MEDIA, R.drawable.ic_media_mute, R.string.nav_action_mute),
    PREVIOUS(NavCategory.MEDIA, R.drawable.ic_media_previous, R.string.nav_action_previous),
    PLAY_PAUSE(NavCategory.MEDIA, R.drawable.ic_media_play_pause, R.string.nav_action_play_pause),
    NEXT(NavCategory.MEDIA, R.drawable.ic_media_next, R.string.nav_action_next),

    SCREENSHOT(NavCategory.SYSTEM, R.drawable.ic_sys_screenshot, R.string.nav_action_screenshot),
    LOCK_SCREEN(NavCategory.SYSTEM, R.drawable.ic_sys_lock, R.string.nav_action_lock),
    POWER_MENU(NavCategory.SYSTEM, R.drawable.ic_sys_power, R.string.nav_action_power_menu),
    SPLIT_SCREEN(NavCategory.SYSTEM, R.drawable.ic_sys_split, R.string.nav_action_split_screen),
    ;

    companion object {
        fun forCategory(category: NavCategory): List<NavAction> = values().filter { it.category == category }
    }
}

object NavActionExecutor {
    fun execute(service: AccessibilityService, action: NavAction) {
        when (action) {
            NavAction.BACK -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            NavAction.HOME -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            NavAction.RECENTS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
            NavAction.NOTIFICATIONS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
            NavAction.QUICK_SETTINGS -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            NavAction.SCREENSHOT -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
            NavAction.LOCK_SCREEN -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
            NavAction.POWER_MENU -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)
            NavAction.SPLIT_SCREEN -> service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
            NavAction.VOLUME_UP -> adjustVolume(service, AudioManager.ADJUST_RAISE)
            NavAction.VOLUME_DOWN -> adjustVolume(service, AudioManager.ADJUST_LOWER)
            NavAction.MUTE -> adjustVolume(service, AudioManager.ADJUST_TOGGLE_MUTE)
            NavAction.PREVIOUS -> sendMediaKey(service, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            NavAction.PLAY_PAUSE -> sendMediaKey(service, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
            NavAction.NEXT -> sendMediaKey(service, KeyEvent.KEYCODE_MEDIA_NEXT)
        }
    }

    fun executeGesture(service: AccessibilityService, kind: com.alex.touchpad.input.SystemGestureKind) {
        val action = when (kind) {
            com.alex.touchpad.input.SystemGestureKind.HOME -> AccessibilityService.GLOBAL_ACTION_HOME
            com.alex.touchpad.input.SystemGestureKind.BACK -> AccessibilityService.GLOBAL_ACTION_BACK
            com.alex.touchpad.input.SystemGestureKind.RECENTS -> AccessibilityService.GLOBAL_ACTION_RECENTS
            com.alex.touchpad.input.SystemGestureKind.NOTIFICATIONS -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
        }
        service.performGlobalAction(action)
    }

    private fun adjustVolume(context: Context, direction: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun sendMediaKey(context: Context, keyCode: Int) {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
