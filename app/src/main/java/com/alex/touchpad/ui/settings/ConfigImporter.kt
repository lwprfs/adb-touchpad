package com.alex.touchpad.ui.settings

import com.alex.touchpad.settings.EdgeZones
import com.alex.touchpad.settings.SettingsRepository

/**
 * Imports the INI format produced by SettingsRepository.exportCurrentConfigAsIni().
 *
 * Every value is validated with the same limits as the Settings UI. Invalid values are rejected
 * (and reported), unknown keys are skipped, and nothing can throw into the caller. Device-specific
 * cursor calibration is intentionally never imported.
 */
object ConfigImporter {

    data class Result(
        val applied: Int,
        val rejected: List<String>,
        val unknown: Int,
        /** False when the file did not contain a single recognisable setting. */
        val recognised: Boolean,
    )

    private val positiveFloat = NumberRule(integer = false, min = 0.0, minInclusive = false)
    private val nonNegativeFloat = NumberRule(integer = false, min = 0.0)
    private val followup = NumberRule(
        integer = false,
        min = SettingsRepository.MIN_FOLLOWUP_STEP_FACTOR.toDouble(),
        max = SettingsRepository.MAX_FOLLOWUP_STEP_FACTOR.toDouble(),
    )

    private val deliberatelyIgnored = setOf(
        "pointer.portrait_cursor_calibration_units_per_px_x",
        "pointer.portrait_cursor_calibration_units_per_px_y",
        "pointer.landscape_cursor_calibration_units_per_px_x",
        "pointer.landscape_cursor_calibration_units_per_px_y",
    )

    fun import(text: String, repo: SettingsRepository): Result {
        val handlers = handlers(repo)
        var section = ""
        var applied = 0
        var unknown = 0
        val rejected = ArrayList<String>()
        text.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("#")) return@forEach
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length - 1).trim().lowercase()
                return@forEach
            }
            val eq = line.indexOf('=')
            if (eq <= 0) return@forEach
            val key = "$section.${line.substring(0, eq).trim().lowercase()}"
            val value = line.substring(eq + 1).trim()
            if (key in deliberatelyIgnored) return@forEach
            val handler = handlers[key]
            if (handler == null) {
                unknown++
                return@forEach
            }
            val ok = runCatching { handler(value) }.getOrDefault(false)
            if (ok) applied++ else rejected += key
        }
        return Result(applied, rejected, unknown, recognised = applied > 0 || rejected.isNotEmpty())
    }

    private fun handlers(repo: SettingsRepository): Map<String, (String) -> Boolean> {
        val map = LinkedHashMap<String, (String) -> Boolean>()

        fun bool(key: String, set: (Boolean) -> Unit) {
            map[key] = { raw -> SettingsValidation.parseBoolean(raw)?.let { set(it); true } ?: false }
        }
        fun int(key: String, min: Int, max: Int = Int.MAX_VALUE, set: (Int) -> Unit) {
            map[key] = { raw -> SettingsValidation.parseIntInRange(raw, min, max)?.let { set(it); true } ?: false }
        }
        fun float(key: String, rule: NumberRule, set: (Float) -> Unit) {
            map[key] = { raw -> SettingsValidation.parseFloatWithRule(raw, rule)?.let { set(it); true } ?: false }
        }
        fun zones(key: String, landscape: Boolean) {
            map[key] = { raw ->
                val parts = raw.split(',').map { it.trim().toIntOrNull() }
                if (parts.size == 4 && parts.all { it != null && it in 0..SettingsRepository.KEEP_ZONE_MAX_PERCENT }) {
                    repo.setKeepZones(landscape, EdgeZones(parts[0]!!, parts[1]!!, parts[2]!!, parts[3]!!))
                    true
                } else {
                    false
                }
            }
        }

        // pointer
        float("pointer.speed_multiplier", positiveFloat) { repo.setSpeedMultiplier(it) }
        bool("pointer.mouse_acceleration_enabled") { repo.setMouseAccelerationEnabled(it) }
        int("pointer.hid_move_chunk_size", 1, 127) { repo.setHidMoveChunkSize(it) }
        float("pointer.pointer_move_deadband_px", nonNegativeFloat) { repo.setPointerMoveDeadbandPx(it) }

        // scroll
        float("scroll.vertical_scroll_pixels_per_step", positiveFloat) { repo.setVerticalScrollPixelsPerStep(it) }
        float("scroll.horizontal_scroll_pixels_per_step", positiveFloat) { repo.setHorizontalScrollPixelsPerStep(it) }
        float("scroll.vertical_followup_step_factor", followup) { repo.setVerticalFollowupStepFactor(it) }
        float("scroll.horizontal_followup_step_factor", followup) { repo.setHorizontalFollowupStepFactor(it) }
        int("scroll.two_finger_scroll_grace_px", 0) { repo.setTwoFingerScrollGraceMs(it) }
        int("scroll.scroll_dispatch_interval_ms", 1) { repo.setScrollDispatchIntervalMs(it) }
        int("scroll.fling_duration_ms", 0) { repo.setFlingDurationMs(it) }
        bool("scroll.one_finger_edge_scroll_enabled") { repo.setOneFingerEdgeScrollEnabled(it) }
        bool("scroll.side_edge_scroll_enabled") { repo.setSideEdgeScrollEnabled(it) }
        int("scroll.edge_scroll_activation_distance_px", 0) { repo.setEdgeScrollRepeatDelayMs(it) }
        float("scroll.edge_scroll_jump_multiplier", positiveFloat) { repo.setEdgeScrollJumpMultiplier(it) }
        bool("scroll.restore_cursor_after_edge_scroll") { repo.setRestoreCursorAfterEdgeScroll(it) }
        bool("scroll.horizontal_two_finger_scroll_inverted") { repo.setHorizontalScrollInverted(it) }
        bool("scroll.vertical_two_finger_scroll_inverted") { repo.setVerticalScrollInverted(it) }
        bool("scroll.horizontal_edge_scroll_inverted") { repo.setEdgeHorizontalScrollInverted(it) }
        bool("scroll.vertical_edge_scroll_inverted") { repo.setEdgeVerticalScrollInverted(it) }

        // drag
        bool("drag.tap_to_drag_enabled") { repo.setTapToDragEnabled(it) }
        int("drag.hold_drag_delay_ms", 0) { repo.setHoldDragDelayMs(it) }
        float("drag.drag_start_slop_px", nonNegativeFloat) { repo.setDragStartSlopPx(it) }
        float("drag.hold_drag_slop_px", nonNegativeFloat) { repo.setHoldDragSlopPx(it) }
        int("drag.drag_release_inertia_ms", 0) { repo.setDragFlickKickMs(it) }
        int("drag.double_click_guard_ms", 0) { repo.setDoubleClickGuardMs(it) }

        // haptics
        val hMin = SettingsRepository.HAPTIC_INTENSITY_MIN
        val hMax = SettingsRepository.HAPTIC_INTENSITY_MAX
        int("haptics.touch_contact_intensity", hMin, hMax) { repo.setHapticTouchContactIntensity(it) }
        int("haptics.click_intensity", hMin, hMax) { repo.setHapticClickIntensity(it) }
        int("haptics.right_click_intensity", hMin, hMax) { repo.setHapticRightClickIntensity(it) }
        int("haptics.drag_start_intensity", hMin, hMax) { repo.setHapticDragStartIntensity(it) }
        int("haptics.overlay_toggle_intensity", hMin, hMax) { repo.setHapticOverlayToggleIntensity(it) }
        int("haptics.fault_intensity", hMin, hMax) { repo.setHapticFaultIntensity(it) }
        int("haptics.scroll_step_intensity", hMin, hMax) { repo.setHapticScrollStepIntensity(it) }
        int("haptics.edge_hit_intensity", hMin, hMax) { repo.setHapticEdgeHitIntensity(it) }
        int("haptics.edge_scroll_start_intensity", hMin, hMax) { repo.setHapticEdgeScrollStartIntensity(it) }

        // system
        int("system.sync_interval_ms", 50, 500) { repo.setSyncIntervalMs(it) }
        bool("system.bottom_nav_bar_passthrough_enabled") { repo.setBottomNavBarPassthroughEnabled(it) }
        bool("system.auto_start_on_boot_enabled") { repo.setAutoStartOnBootEnabled(it) }
        bool("system.debug_overlay_enabled") { repo.setDebugOverlayEnabled(it) }
        bool("system.quick_toggle_overlay_enabled") { repo.setQuickToggleOverlayEnabled(it) }
        bool("system.quick_toggle_right_auto_rotate_enabled") { repo.setQuickToggleRightAutoRotateEnabled(it) }

        // touchpad window
        bool("touchpad_window.window_mode_enabled") { repo.setTouchpadWindowModeEnabled(it) }
        int("touchpad_window.window_width_percent", SettingsRepository.WINDOW_SIZE_MIN, 100) { repo.setWindowWidthPercent(it) }
        int("touchpad_window.window_height_percent", SettingsRepository.WINDOW_HEIGHT_MIN, SettingsRepository.WINDOW_HEIGHT_MAX) { repo.setWindowHeightPercent(it) }
        int("touchpad_window.window_opacity_percent", SettingsRepository.WINDOW_OPACITY_MIN, 100) { repo.setWindowOpacityPercent(it) }
        int("touchpad_window.scroll_strip_sensitivity_percent", 50, 300) { repo.setScrollStripSensitivityPercent(it) }
        bool("touchpad_window.nav_bar_enabled") { repo.setNavBarEnabled(it) }
        bool("touchpad_window.nav_strip_always_visible") { repo.setNavStripAlwaysVisible(it) }

        // gestures
        bool("gestures.tap_to_click_enabled") { repo.setTapToClickEnabled(it) }
        int("gestures.tap_timeout_ms", 100, 1500) { repo.setTapTimeoutMs(it) }
        int("gestures.double_tap_interval_ms", 100, 1000) { repo.setDoubleTapIntervalMs(it) }
        bool("gestures.two_finger_tap_enabled") { repo.setTwoFingerTapEnabled(it) }
        bool("gestures.two_finger_long_press_enabled") { repo.setTwoFingerLongPressEnabled(it) }
        bool("gestures.two_finger_scroll_enabled") { repo.setTwoFingerScrollEnabled(it) }
        bool("gestures.three_finger_tap_enabled") { repo.setThreeFingerTapEnabled(it) }
        bool("gestures.three_finger_swipe_enabled") { repo.setThreeFingerSwipeEnabled(it) }

        // fullscreen edge zones
        bool("fullscreen_edge_zones.keep_edges_enabled") { repo.setKeepEdgesEnabled(it) }
        bool("fullscreen_edge_zones.keep_edges_landscape_enabled") { repo.setKeepEdgesLandscapeEnabled(it) }
        zones("fullscreen_edge_zones.portrait_ltrb_percent", landscape = false)
        zones("fullscreen_edge_zones.landscape_ltrb_percent", landscape = true)

        // service
        bool("service.stop_on_screen_off_enabled") { repo.setStopOnScreenOffEnabled(it) }
        bool("service.hold_power_stop_enabled") { repo.setHoldPowerStopEnabled(it) }
        bool("service.keep_service_enabled") { repo.setKeepServiceEnabled(it) }
        return map
    }
}
