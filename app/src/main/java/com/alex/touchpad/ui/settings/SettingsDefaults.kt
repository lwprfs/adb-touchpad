package com.alex.touchpad.ui.settings

import com.alex.touchpad.settings.SettingsRepository
import com.alex.touchpad.settings.SwipeAction

/**
 * Restores settings to the defaults baked into SettingsRepository (its DEFAULT_* constants and the
 * inline defaults of its loaders). Cursor calibration and the endpoint are deliberately left alone:
 * they are measured/device-specific rather than preferences.
 */
object SettingsDefaults {
    fun resetAll(repo: SettingsRepository) {
        // Pointer
        repo.setSpeedMultiplier(1.0f)
        repo.setMouseAccelerationEnabled(SettingsRepository.DEFAULT_MOUSE_ACCELERATION_ENABLED)
        repo.setPointerMoveDeadbandPx(SettingsRepository.DEFAULT_POINTER_MOVE_DEADBAND_PX)
        repo.setHidMoveChunkSize(SettingsRepository.DEFAULT_HID_MOVE_CHUNK_SIZE)

        // Touchpad window
        repo.setWindowWidthPercent(100)
        repo.setWindowHeightPercent(100)
        repo.setWindowProportional(true)
        repo.setWindowOpacityPercent(100)
        repo.setScrollStripSensitivityPercent(100)
        repo.setScrollStripInverted(false)
        repo.setWindowPosition(-1, -1)

        // Gestures
        repo.setTapToClickEnabled(true)
        repo.setTapTimeoutMs(560)
        repo.setDoubleTapIntervalMs(320)
        repo.setTwoFingerTapEnabled(true)
        repo.setTwoFingerLongPressEnabled(true)
        repo.setTwoFingerScrollEnabled(true)
        repo.setThreeFingerTapEnabled(true)
        repo.setThreeFingerSwipeEnabled(true)
        repo.setSwipeUpAction(SwipeAction.HOME)
        repo.setSwipeDownAction(SwipeAction.NOTIFICATIONS)
        repo.setSwipeLeftAction(SwipeAction.BACK)
        repo.setSwipeRightAction(SwipeAction.RECENTS)
        repo.setTapToDragEnabled(SettingsRepository.DEFAULT_TAP_TO_DRAG_ENABLED)
        repo.setHoldDragDelayMs(SettingsRepository.DEFAULT_HOLD_DRAG_DELAY_MS)
        repo.setDragStartSlopPx(SettingsRepository.DEFAULT_DRAG_START_SLOP_PX)
        repo.setHoldDragSlopPx(SettingsRepository.DEFAULT_HOLD_DRAG_SLOP_PX)
        repo.setDragFlickKickMs(SettingsRepository.DEFAULT_DRAG_FLICK_KICK_MS)
        repo.setDoubleClickGuardMs(SettingsRepository.DEFAULT_DOUBLE_CLICK_GUARD_MS)
        repo.setTwoFingerScrollGraceMs(SettingsRepository.DEFAULT_TWO_FINGER_SCROLL_GRACE_MS)
        repo.setOneFingerEdgeScrollEnabled(SettingsRepository.DEFAULT_ONE_FINGER_EDGE_SCROLL_ENABLED)

        // Scrolling
        repo.setVerticalScrollPixelsPerStep(SettingsRepository.DEFAULT_VERTICAL_SCROLL_PIXELS_PER_STEP)
        repo.setHorizontalScrollPixelsPerStep(SettingsRepository.DEFAULT_HORIZONTAL_SCROLL_PIXELS_PER_STEP)
        repo.setVerticalFollowupStepFactor(SettingsRepository.DEFAULT_VERTICAL_FOLLOWUP_STEP_FACTOR)
        repo.setHorizontalFollowupStepFactor(SettingsRepository.DEFAULT_HORIZONTAL_FOLLOWUP_STEP_FACTOR)
        repo.setVerticalScrollInverted(SettingsRepository.DEFAULT_VERTICAL_SCROLL_INVERTED)
        repo.setHorizontalScrollInverted(SettingsRepository.DEFAULT_HORIZONTAL_SCROLL_INVERTED)
        repo.setEdgeVerticalScrollInverted(SettingsRepository.DEFAULT_EDGE_VERTICAL_SCROLL_INVERTED)
        repo.setEdgeHorizontalScrollInverted(SettingsRepository.DEFAULT_EDGE_HORIZONTAL_SCROLL_INVERTED)
        repo.setSideEdgeScrollEnabled(SettingsRepository.DEFAULT_SIDE_EDGE_SCROLL_ENABLED)
        repo.setEdgeScrollRepeatDelayMs(SettingsRepository.DEFAULT_EDGE_SCROLL_REPEAT_DELAY_MS)
        repo.setEdgeScrollJumpMultiplier(SettingsRepository.DEFAULT_EDGE_SCROLL_JUMP_MULTIPLIER)
        repo.setRestoreCursorAfterEdgeScroll(SettingsRepository.DEFAULT_RESTORE_CURSOR_AFTER_EDGE_SCROLL)
        repo.setScrollDispatchIntervalMs(SettingsRepository.DEFAULT_SCROLL_DISPATCH_INTERVAL_MS)
        repo.setFlingDurationMs(SettingsRepository.DEFAULT_FLING_DURATION_MS)

        // Fullscreen
        repo.setKeepEdgesEnabled(false)
        repo.setKeepEdgesLinked(true)
        repo.setKeepEdgesLandscapeEnabled(true)
        repo.setKeepEdgesLiveApply(false)
        val zones = com.alex.touchpad.settings.EdgeZones()
        repo.setKeepZones(landscape = false, zones = zones)
        repo.setKeepZones(landscape = true, zones = zones)

        // Navigation
        repo.setNavBarEnabled(true)
        repo.setNavStripAlwaysVisible(SettingsRepository.DEFAULT_NAV_STRIP_ALWAYS)
        repo.setNavCategoryNavigationEnabled(true)
        repo.setNavCategoryMediaEnabled(true)
        repo.setNavCategorySystemEnabled(true)
        repo.setBottomNavBarPassthroughEnabled(SettingsRepository.DEFAULT_BOTTOM_NAV_BAR_PASSTHROUGH_ENABLED)
        repo.setQuickToggleOverlayEnabled(SettingsRepository.DEFAULT_QUICK_TOGGLE_OVERLAY_ENABLED)
        repo.setQuickToggleRightAutoRotateEnabled(SettingsRepository.DEFAULT_QUICK_TOGGLE_RIGHT_AUTO_ROTATE_ENABLED)

        // Haptics
        repo.setHapticTouchContactIntensity(SettingsRepository.DEFAULT_HAPTIC_TOUCH_CONTACT_INTENSITY)
        repo.setHapticClickIntensity(SettingsRepository.DEFAULT_HAPTIC_CLICK_INTENSITY)
        repo.setHapticRightClickIntensity(SettingsRepository.DEFAULT_HAPTIC_RIGHT_CLICK_INTENSITY)
        repo.setHapticDragStartIntensity(SettingsRepository.DEFAULT_HAPTIC_DRAG_START_INTENSITY)
        repo.setHapticOverlayToggleIntensity(SettingsRepository.DEFAULT_HAPTIC_OVERLAY_TOGGLE_INTENSITY)
        repo.setHapticFaultIntensity(SettingsRepository.DEFAULT_HAPTIC_FAULT_INTENSITY)
        repo.setHapticScrollStepIntensity(SettingsRepository.DEFAULT_HAPTIC_SCROLL_STEP_INTENSITY)
        repo.setHapticEdgeHitIntensity(SettingsRepository.DEFAULT_HAPTIC_EDGE_HIT_INTENSITY)
        repo.setHapticEdgeScrollStartIntensity(SettingsRepository.DEFAULT_HAPTIC_EDGE_SCROLL_START_INTENSITY)

        // System & service
        repo.setAutoStartOnBootEnabled(SettingsRepository.DEFAULT_AUTO_START_ON_BOOT_ENABLED)
        repo.setKeepServiceEnabled(true)
        repo.setStopOnScreenOffEnabled(true)
        repo.setHoldPowerStopEnabled(true)
        repo.setStopAlsoDisconnects(false)

        // Advanced
        repo.setSyncIntervalMs(SettingsRepository.DEFAULT_SYNC_INTERVAL_MS)
        repo.setDebugOverlayEnabled(SettingsRepository.DEFAULT_DEBUG_OVERLAY_ENABLED)
    }
}
