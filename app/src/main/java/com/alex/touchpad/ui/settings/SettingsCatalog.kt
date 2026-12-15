package com.alex.touchpad.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.BuildConfig
import com.alex.touchpad.R
import com.alex.touchpad.settings.SettingsRepository
import com.alex.touchpad.settings.SwipeAction
import com.alex.touchpad.ui.HelpActivity
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.backend.ShizukuShell
import com.alex.touchpad.ui.status.RuntimeActions
import com.alex.touchpad.update.CheckInterval
import com.alex.touchpad.update.UpdateActivity
import com.alex.touchpad.update.UpdateChannel
import com.alex.touchpad.update.UpdateInstallerType
import com.alex.touchpad.update.UpdatePrefs
import rikka.shizuku.Shizuku
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch

/**
 * The single source of truth for what appears in Settings. Every setting that existed in the old
 * tabbed UI is listed here exactly once (the operating-mode switch is shown in both mode categories).
 * Ranges come from SettingsRepository coercions and backend constants, never from guesses.
 */
object SettingsCatalog {

    const val MOUSE = "mouse"
    const val TOUCHPAD = "touchpad"
    const val GESTURES = "gestures"
    const val SCROLLING = "scrolling"
    const val FULLSCREEN = "fullscreen"
    const val NAVIGATION = "navigation"
    const val HAPTICS = "haptics"
    const val SYSTEM = "system"
    const val UPDATES = "updates"
    const val ADVANCED = "advanced"
    const val CONFIGURATION = "configuration"

    val categories: List<SettingsCategory> by lazy { buildCategories() }

    fun find(id: String): SettingsCategory? = categories.firstOrNull { it.id == id }

    // ---- Requirements -------------------------------------------------------------------------

    private val touchpadModeNote = Requirement(
        flow = { it.touchpadWindowModeEnabled },
        message = "These options apply in Touchpad mode. Choose Touchpad on Home (or switch below) to use them.",
        blocking = false,
    )
    private val fullscreenModeNote = Requirement(
        flow = { it.touchpadWindowModeEnabled },
        message = "These options apply in Fullscreen Mouse mode. Choose it on Home (or switch above) to use them.",
        blocking = false,
        invert = true,
    )
    private val needsTapToClick = Requirement({ it.tapToClickEnabled }, "Requires \"Tap to click\".")
    private val needsThreeFingerSwipe = Requirement({ it.threeFingerSwipeEnabled }, "Requires \"Three-finger swipe\".")
    private val needsEdgeScroll = Requirement({ it.oneFingerEdgeScrollEnabled }, "Requires \"One-finger edge scrolling\" (Gestures).")
    private val needsNavBar = Requirement({ it.navBarEnabled }, "Requires \"Show toolbox\".")
    private val needsKeepEdges = Requirement({ it.keepEdgesEnabled }, "Requires \"Keep normal touch on screen edges\".")
    private val needsNavBarSoft = Requirement(
        flow = { it.navBarEnabled },
        message = "Buttons only appear while \"Show toolbox\" is on.",
        blocking = false,
    )
    private val needsQuickToggle = Requirement({ it.quickToggleOverlayEnabled }, "Requires \"Corner overlay toggle\".")

    // ---- Small builders -----------------------------------------------------------------------

    private fun sw(
        title: String,
        description: String?,
        state: (SettingsRepository) -> kotlinx.coroutines.flow.StateFlow<Boolean>,
        onChange: (SettingsRepository, Boolean) -> Unit,
        requires: Requirement? = null,
        badge: BadgeKind? = null,
    ) = SwitchSetting(title, description, state, onChange, requires, badge)

    private fun slider(
        title: String,
        description: String?,
        state: (SettingsRepository) -> kotlinx.coroutines.flow.StateFlow<Int>,
        min: Int,
        max: Int,
        unit: String,
        onChange: (SettingsRepository, Int) -> Unit,
        requires: Requirement? = null,
    ) = SliderSetting(title, description, state, min, max, unit, onChange, requires)

    private fun num(
        title: String,
        description: String?,
        state: (SettingsRepository) -> kotlinx.coroutines.flow.StateFlow<Number>,
        rule: NumberRule,
        onCommit: (SettingsRepository, Double) -> Unit,
        requires: Requirement? = null,
    ) = NumberSetting(title, description, state, rule, onCommit, requires)

    private fun swipeDropdown(
        title: String,
        description: String,
        read: (SettingsRepository) -> kotlinx.coroutines.flow.StateFlow<SwipeAction>,
        write: (SettingsRepository, SwipeAction) -> Unit,
    ) = DropdownSetting(
        title = title,
        description = description,
        options = listOf("None", "Home", "Back", "Recent apps", "Notifications"),
        current = { read(it).value.ordinal },
        changes = { read(it) },
        onSelect = { repo, index -> write(repo, SwipeAction.values()[index.coerceIn(0, SwipeAction.values().size - 1)]) },
        requires = needsThreeFingerSwipe,
    )

    private fun modeDropdown() = DropdownSetting(
        title = "Operating mode",
        description = "Fullscreen Mouse uses the whole screen as a mouse surface; Touchpad uses a floating pad. Also selectable on Home.",
        options = listOf("Fullscreen Mouse", "Touchpad"),
        current = { if (it.touchpadWindowModeEnabled.value) 1 else 0 },
        changes = { it.touchpadWindowModeEnabled },
        onSelect = { repo, index -> repo.setTouchpadWindowModeEnabled(index == 1) },
    )

    private fun haptic(
        title: String,
        description: String,
        state: (SettingsRepository) -> kotlinx.coroutines.flow.StateFlow<Int>,
        onChange: (SettingsRepository, Int) -> Unit,
    ) = slider(
        title, description, state,
        SettingsRepository.HAPTIC_INTENSITY_MIN, SettingsRepository.HAPTIC_INTENSITY_MAX, "", onChange,
    )

    private val positiveFloat = NumberRule(integer = false, min = 0.0, minInclusive = false)
    private fun nonNegativeInt(unit: String) = NumberRule(integer = true, min = 0.0, unit = unit)
    private fun nonNegativeFloat(unit: String) = NumberRule(integer = false, min = 0.0, unit = unit)
    private val followupRule = NumberRule(
        integer = false,
        min = SettingsRepository.MIN_FOLLOWUP_STEP_FACTOR.toDouble(),
        max = SettingsRepository.MAX_FOLLOWUP_STEP_FACTOR.toDouble(),
    )

    // ---- Categories ---------------------------------------------------------------------------

    private fun buildCategories(): List<SettingsCategory> = listOf(
        mouseCategory(),
        touchpadCategory(),
        gesturesCategory(),
        scrollingCategory(),
        fullscreenCategory(),
        navigationCategory(),
        hapticsCategory(),
        systemCategory(),
        updatesCategory(),
        advancedCategory(),
        configurationCategory(),
    )

    private fun mouseCategory() = SettingsCategory(
        MOUSE, R.string.cat_mouse_title, R.string.cat_mouse_desc, R.drawable.ic_ui_mouse,
        listOf(
            SettingsSection(
                "Pointer movement", null,
                listOf(
                    num(
                        "Pointer sensitivity", "How far the cursor moves per finger movement. Higher is faster.",
                        { it.speedMultiplier }, positiveFloat.copy(unit = "×"),
                        { r, v -> r.setSpeedMultiplier(v.toFloat()) },
                    ),
                    sw(
                        "Mouse acceleration", "Move the cursor faster when the finger moves quickly.",
                        { it.mouseAccelerationEnabled }, { r, v -> r.setMouseAccelerationEnabled(v) },
                    ),
                    num(
                        "Movement deadband", "Ignore finger movement smaller than this. 0 disables the deadband.",
                        { it.pointerMoveDeadbandPx }, nonNegativeFloat("px"),
                        { r, v -> r.setPointerMoveDeadbandPx(v.toFloat()) },
                    ),
                ),
            ),
            SettingsSection(
                "Calibration", "Teaches the app how far the system cursor moves per pixel, so it lands where you expect.",
                listOf(
                    CalibrationSetting(landscape = false),
                    CalibrationSetting(landscape = true),
                    ActionSetting(
                        title = "Clear calibration data",
                        description = "Removes the measured values for both orientations.",
                        buttonLabel = "Clear",
                        destructive = true,
                        confirmMessage = "Clear the portrait and landscape cursor calibration?",
                        onClick = { ctx ->
                            ctx.repo.clearCursorCalibration()
                            toast(ctx.fragment, R.string.calibrate_cursor_cleared)
                        },
                    ),
                ),
            ),
            SettingsSection(
                "Advanced", null,
                listOf(
                    slider(
                        "HID movement chunk size", "Largest single cursor step sent to the input device. The backend accepts 1–127.",
                        { it.hidMoveChunkSize }, 1, 127, "px", { r, v -> r.setHidMoveChunkSize(v) },
                    ),
                ),
            ),
        ),
    )

    private fun touchpadCategory() = SettingsCategory(
        TOUCHPAD, R.string.cat_touchpad_title, R.string.cat_touchpad_desc, R.drawable.ic_ui_touchpad,
        listOf(
            SettingsSection("Mode", null, listOf(modeDropdown())),
            SettingsSection(
                "Floating window size", null,
                listOf(
                    SliderSetting(
                        "Width", "Pad width as a share of the screen.",
                        { it.windowWidthPercent }, SettingsRepository.WINDOW_SIZE_MIN, 100, "%",
                        { r, v ->
                            r.setWindowWidthPercent(v)
                            if (r.windowProportional.value) r.setWindowHeightPercent(v)
                        },
                        touchpadModeNote,
                    ),
                    SliderSetting(
                        "Height", "Pad height relative to its default.",
                        { it.windowHeightPercent }, SettingsRepository.WINDOW_HEIGHT_MIN, SettingsRepository.WINDOW_HEIGHT_MAX, "%",
                        { r, v ->
                            r.setWindowHeightPercent(v)
                            if (r.windowProportional.value) r.setWindowWidthPercent(v)
                        },
                        touchpadModeNote,
                    ),
                    sw(
                        "Keep proportions", "Changing width or height changes the other one too.",
                        { it.windowProportional }, { r, v -> r.setWindowProportional(v) }, touchpadModeNote,
                    ),
                    ActionSetting(
                        title = "Reset size", description = "Return the pad to its default size.", buttonLabel = "Reset",
                        onClick = { ctx ->
                            ctx.repo.resetWindowSize()
                            toast(ctx.fragment, R.string.settings_size_reset)
                        },
                    ),
                ),
            ),
            SettingsSection(
                "Position", "Drag the pad by its handle to move it.",
                listOf(
                    InfoSetting(
                        "Current position",
                        value = { ctx ->
                            val x = ctx.repo.windowPosX.value
                            val y = ctx.repo.windowPosY.value
                            if (x < 0 || y < 0) "Default" else "$x, $y px"
                        },
                        refreshOn = { r -> kotlinx.coroutines.flow.merge(r.windowPosX, r.windowPosY) },
                    ),
                    ActionSetting(
                        title = "Reset position", description = "Move the pad back to its default place.", buttonLabel = "Reset",
                        onClick = { ctx ->
                            ctx.repo.setWindowPosition(-1, -1)
                            toast(ctx.fragment, R.string.home_pad_position_reset)
                        },
                    ),
                ),
            ),
            SettingsSection(
                "Appearance", null,
                listOf(
                    slider(
                        "Opacity", "How see-through the pad is.",
                        { it.windowOpacityPercent }, SettingsRepository.WINDOW_OPACITY_MIN, 100, "%",
                        { r, v -> r.setWindowOpacityPercent(v) }, touchpadModeNote,
                    ),
                    slider(
                        "Scroll strip sensitivity", "Speed of the scroll strip at the pad's edge.",
                        { it.scrollStripSensitivityPercent }, 50, 300, "%",
                        { r, v -> r.setScrollStripSensitivityPercent(v) }, touchpadModeNote,
                    ),
                    sw(
                        "Invert scroll strip", "Reverse the scroll strip direction.",
                        { it.scrollStripInverted }, { r, v -> r.setScrollStripInverted(v) }, touchpadModeNote,
                    ),
                ),
            ),
        ),
    )

    private fun gesturesCategory() = SettingsCategory(
        GESTURES, R.string.cat_gestures_title, R.string.cat_gestures_desc, R.drawable.ic_ui_gestures,
        listOf(
            SettingsSection(
                "Clicking", null,
                listOf(
                    sw("Tap to click", "A one-finger tap performs a left click.", { it.tapToClickEnabled }, { r, v -> r.setTapToClickEnabled(v) }),
                    slider(
                        "Tap timeout", "Longest touch that still counts as a tap.", { it.tapTimeoutMs }, 100, 1500, "ms",
                        { r, v -> r.setTapTimeoutMs(v) }, needsTapToClick,
                    ),
                    slider(
                        "Double-tap interval", "Maximum gap between two taps for a double click.", { it.doubleTapIntervalMs }, 100, 1000, "ms",
                        { r, v -> r.setDoubleTapIntervalMs(v) }, needsTapToClick,
                    ),
                    sw("Two-finger tap", "A two-finger tap performs a right click.", { it.twoFingerTapEnabled }, { r, v -> r.setTwoFingerTapEnabled(v) }),
                    sw("Two-finger long press", "Hold two fingers to right-click.", { it.twoFingerLongPressEnabled }, { r, v -> r.setTwoFingerLongPressEnabled(v) }),
                    sw("Three-finger tap", "A three-finger tap performs a middle click.", { it.threeFingerTapEnabled }, { r, v -> r.setThreeFingerTapEnabled(v) }),
                ),
            ),
            SettingsSection(
                "Dragging", null,
                listOf(
                    sw("Tap to drag", "Tap, then touch again and move to drag (double-tap-to-drag).", { it.tapToDragEnabled }, { r, v -> r.setTapToDragEnabled(v) }),
                    num(
                        "Hold-to-drag delay", "How long to hold before a drag starts.", { it.holdDragDelayMs }, nonNegativeInt("ms"),
                        { r, v -> r.setHoldDragDelayMs(v.toInt()) },
                    ),
                    num(
                        "Drag start threshold", "Movement needed before a drag begins.", { it.dragStartSlopPx }, nonNegativeFloat("px"),
                        { r, v -> r.setDragStartSlopPx(v.toFloat()) },
                    ),
                    num(
                        "Hold movement tolerance", "Finger movement allowed while arming a hold-to-drag.", { it.holdDragSlopPx }, nonNegativeFloat("px"),
                        { r, v -> r.setHoldDragSlopPx(v.toFloat()) },
                    ),
                ),
            ),
            SettingsSection(
                "Scrolling gestures", null,
                listOf(
                    sw("Two-finger scrolling", "Scroll by moving two fingers.", { it.twoFingerScrollEnabled }, { r, v -> r.setTwoFingerScrollEnabled(v) }),
                    sw(
                        "One-finger edge scrolling", "Push a finger past the pad edge to scroll (one-handed mode).",
                        { it.oneFingerEdgeScrollEnabled }, { r, v -> r.setOneFingerEdgeScrollEnabled(v) },
                    ),
                ),
            ),
            SettingsSection(
                "Three-finger swipes", null,
                listOf(
                    sw("Three-finger swipe", "Swipe with three fingers to trigger system actions.", { it.threeFingerSwipeEnabled }, { r, v -> r.setThreeFingerSwipeEnabled(v) }),
                    swipeDropdown("Swipe up", "Action for an upward swipe.", { it.swipeUpAction }, { r, a -> r.setSwipeUpAction(a) }),
                    swipeDropdown("Swipe down", "Action for a downward swipe.", { it.swipeDownAction }, { r, a -> r.setSwipeDownAction(a) }),
                    swipeDropdown("Swipe left", "Action for a leftward swipe.", { it.swipeLeftAction }, { r, a -> r.setSwipeLeftAction(a) }),
                    swipeDropdown("Swipe right", "Action for a rightward swipe.", { it.swipeRightAction }, { r, a -> r.setSwipeRightAction(a) }),
                ),
            ),
        ),
    )

    private fun scrollingCategory() = SettingsCategory(
        SCROLLING, R.string.cat_scrolling_title, R.string.cat_scrolling_desc, R.drawable.ic_ui_scroll,
        listOf(
            SettingsSection(
                "Vertical scrolling", null,
                listOf(
                    num(
                        "Scroll sensitivity", "Finger travel per scroll step. Higher means slower scrolling.",
                        { it.verticalScrollPixelsPerStep }, positiveFloat.copy(unit = "px"),
                        { r, v -> r.setVerticalScrollPixelsPerStep(v.toFloat()) },
                    ),
                    num(
                        "Scroll acceleration", "Speed-up applied to follow-up steps while scrolling continues.",
                        { it.verticalFollowupStepFactor }, followupRule.copy(unit = "×"),
                        { r, v -> r.setVerticalFollowupStepFactor(v.toFloat()) },
                    ),
                    sw("Invert vertical scrolling", "Reverse two-finger vertical scroll.", { it.verticalScrollInverted }, { r, v -> r.setVerticalScrollInverted(v) }),
                ),
            ),
            SettingsSection(
                "Horizontal scrolling", null,
                listOf(
                    num(
                        "Scroll sensitivity", "Finger travel per scroll step. Higher means slower scrolling.",
                        { it.horizontalScrollPixelsPerStep }, positiveFloat.copy(unit = "px"),
                        { r, v -> r.setHorizontalScrollPixelsPerStep(v.toFloat()) },
                    ),
                    num(
                        "Scroll acceleration", "Speed-up applied to follow-up steps while scrolling continues.",
                        { it.horizontalFollowupStepFactor }, followupRule.copy(unit = "×"),
                        { r, v -> r.setHorizontalFollowupStepFactor(v.toFloat()) },
                    ),
                    sw("Invert horizontal scrolling", "Reverse two-finger horizontal scroll.", { it.horizontalScrollInverted }, { r, v -> r.setHorizontalScrollInverted(v) }),
                ),
            ),
            SettingsSection(
                "Fling & timing", null,
                listOf(
                    num(
                        "Fling inertia", "How long scrolling coasts after lifting your fingers. 0 disables fling.",
                        { it.flingDurationMs }, nonNegativeInt("ms"), { r, v -> r.setFlingDurationMs(v.toInt()) },
                    ),
                    num(
                        "Scroll dispatch interval", "Time between scroll updates. Lower is faster and smoother.",
                        { it.scrollDispatchIntervalMs }, NumberRule(integer = true, min = 1.0, unit = "ms"),
                        { r, v -> r.setScrollDispatchIntervalMs(v.toInt()) },
                    ),
                ),
            ),
            SettingsSection(
                "Edge scrolling", "One-finger edge scrolling is switched on in Gestures.",
                listOf(
                    sw("Side edge scrolling", "Also scroll when pushing at the left and right edges.", { it.sideEdgeScrollEnabled }, { r, v -> r.setSideEdgeScrollEnabled(v) }, needsEdgeScroll),
                    num(
                        "Activation distance", "How far to push beyond the edge before scrolling starts.",
                        { it.edgeScrollRepeatDelayMs }, nonNegativeInt("px"), { r, v -> r.setEdgeScrollRepeatDelayMs(v.toInt()) }, needsEdgeScroll,
                    ),
                    num(
                        "Cursor jump multiplier", "Scales the cursor jump when an edge scroll begins.",
                        { it.edgeScrollJumpMultiplier }, positiveFloat.copy(unit = "×"),
                        { r, v -> r.setEdgeScrollJumpMultiplier(v.toFloat()) }, needsEdgeScroll,
                    ),
                    sw("Invert edge vertical scroll", null, { it.edgeVerticalScrollInverted }, { r, v -> r.setEdgeVerticalScrollInverted(v) }, needsEdgeScroll),
                    sw("Invert edge horizontal scroll", null, { it.edgeHorizontalScrollInverted }, { r, v -> r.setEdgeHorizontalScrollInverted(v) }, needsEdgeScroll),
                ),
            ),
            SettingsSection(
                "Cursor restoration", null,
                listOf(
                    sw(
                        "Restore cursor after edge scroll", "Put the cursor back where it was before the edge scroll.",
                        { it.restoreCursorAfterEdgeScroll }, { r, v -> r.setRestoreCursorAfterEdgeScroll(v) }, needsEdgeScroll,
                    ),
                ),
            ),
        ),
    )

    private fun fullscreenCategory() = SettingsCategory(
        FULLSCREEN, R.string.cat_fullscreen_title, R.string.cat_fullscreen_desc, R.drawable.ic_ui_fullscreen,
        listOf(
            SettingsSection("Mode", null, listOf(modeDropdown())),
            SettingsSection(
                "Mouse controls", null,
                listOf(
                    InfoSetting(
                        "How it works",
                        "The whole screen acts as a mouse surface. Gestures and pointer settings from the other categories apply. Corner controls and the navigation passthrough are in Navigation controls.",
                    ),
                ),
            ),
            SettingsSection(
                "Edge strips", "Keep a strip along the screen edges where touches go to the apps underneath.",
                listOf(
                    sw(
                        "Keep normal touch on screen edges", "Leave the edges usable for system gestures.",
                        { it.keepEdgesEnabled }, { r, v -> r.setKeepEdgesEnabled(v) }, fullscreenModeNote,
                    ),
                    sw("Link all sides", "Resize every edge together.", { it.keepEdgesLinked }, { r, v -> r.setKeepEdgesLinked(v) }, needsKeepEdges),
                    sw("Use in landscape", "Also keep edge strips when the screen is rotated.", { it.keepEdgesLandscapeEnabled }, { r, v -> r.setKeepEdgesLandscapeEnabled(v) }, needsKeepEdges),
                    sw("Apply while dragging", "Update the live overlay immediately as you adjust the strips.", { it.keepEdgesLiveApply }, { r, v -> r.setKeepEdgesLiveApply(v) }, needsKeepEdges),
                    EdgeZonesSetting(needsKeepEdges),
                ),
            ),
        ),
    )

    private fun navigationCategory() = SettingsCategory(
        NAVIGATION, R.string.cat_navigation_title, R.string.cat_navigation_desc, R.drawable.ic_ui_navigation,
        listOf(
            SettingsSection(
                "Toolbox", "A toolbox button on the floating pad opens a compact panel with Back, Home, Recents, Notifications, Quick settings and more. Changes apply immediately, also while the touchpad is running.",
                listOf(
                    sw("Show toolbox", "Add a toolbox button to the pad. Tap it to open the navigation panel; choosing an action closes the panel.", { it.navBarEnabled }, { r, v -> r.setNavBarEnabled(v) }, touchpadModeNote),
                    sw("Always show navigation strip", "Also keep the old always-visible button strip under the pad. Off by default; the toolbox does the same job without taking space.", { it.navStripAlwaysVisible }, { r, v -> r.setNavStripAlwaysVisible(v) }, needsNavBar),
                    sw("Navigation buttons", "Back, Home, Recents, notification shade and quick settings.", { it.navCategoryNavigationEnabled }, { r, v -> r.setNavCategoryNavigationEnabled(v) }, needsNavBar),
                    sw("Media buttons", "Volume, mute, previous, play/pause and next.", { it.navCategoryMediaEnabled }, { r, v -> r.setNavCategoryMediaEnabled(v) }, needsNavBar),
                    sw("System buttons", "Screenshot, lock, power menu and split screen.", { it.navCategorySystemEnabled }, { r, v -> r.setNavCategorySystemEnabled(v) }, needsNavBar),
                ),
            ),
            SettingsSection(
                "Customize touchpad", "Applies to the floating pad in Touchpad mode. Changes apply immediately.",
                listOf(
                    NavLayoutSetting(needsNavBarSoft),
                ),
            ),
            SettingsSection(
                "Fullscreen mouse", null,
                listOf(
                    sw(
                        "Navigation bar passthrough", "Let touches on the system navigation bar reach it instead of being captured.",
                        { it.bottomNavBarPassthroughEnabled }, { r, v -> r.setBottomNavBarPassthroughEnabled(v) },
                    ),
                ),
            ),
            SettingsSection(
                "Corner controls", null,
                listOf(
                    sw("Corner overlay toggle", "Small corner control to switch the overlay on and off.", { it.quickToggleOverlayEnabled }, { r, v -> r.setQuickToggleOverlayEnabled(v) }),
                    sw(
                        "Auto-rotate toggle", "Right corner control toggles screen auto-rotate (needs the shell daemon).",
                        { it.quickToggleRightAutoRotateEnabled }, { r, v -> r.setQuickToggleRightAutoRotateEnabled(v) }, needsQuickToggle,
                    ),
                ),
            ),
        ),
    )

    private fun hapticsCategory() = SettingsCategory(
        HAPTICS, R.string.cat_haptics_title, R.string.cat_haptics_desc, R.drawable.ic_ui_haptics,
        listOf(
            SettingsSection(
                "Touch & clicks", "0 turns a vibration off, 255 is the strongest.",
                listOf(
                    haptic("Touch feedback", "When a finger touches the pad.", { it.hapticTouchContactIntensity }, { r, v -> r.setHapticTouchContactIntensity(v) }),
                    haptic("Left-click feedback", "On a left click.", { it.hapticClickIntensity }, { r, v -> r.setHapticClickIntensity(v) }),
                    haptic("Right-click feedback", "On a right click.", { it.hapticRightClickIntensity }, { r, v -> r.setHapticRightClickIntensity(v) }),
                    haptic("Drag-start feedback", "When a drag begins.", { it.hapticDragStartIntensity }, { r, v -> r.setHapticDragStartIntensity(v) }),
                ),
            ),
            SettingsSection(
                "Scrolling", null,
                listOf(
                    haptic("Scroll feedback", "On each scroll step.", { it.hapticScrollStepIntensity }, { r, v -> r.setHapticScrollStepIntensity(v) }),
                    haptic("Edge-hit feedback", "When the finger reaches the pad edge.", { it.hapticEdgeHitIntensity }, { r, v -> r.setHapticEdgeHitIntensity(v) }),
                    haptic("Edge-scroll feedback", "When edge scrolling starts.", { it.hapticEdgeScrollStartIntensity }, { r, v -> r.setHapticEdgeScrollStartIntensity(v) }),
                ),
            ),
            SettingsSection(
                "System", null,
                listOf(
                    haptic("Overlay toggle feedback", "When touch capture turns on or off.", { it.hapticOverlayToggleIntensity }, { r, v -> r.setHapticOverlayToggleIntensity(v) }),
                    haptic("Error feedback", "When a safety fault stops input.", { it.hapticFaultIntensity }, { r, v -> r.setHapticFaultIntensity(v) }),
                ),
            ),
        ),
    )

    private fun systemCategory() = SettingsCategory(
        SYSTEM, R.string.cat_system_title, R.string.cat_system_desc, R.drawable.ic_ui_power,
        listOf(
            SettingsSection(
                "Startup & background", null,
                listOf(
                    sw("Start on boot", "Reconnect and restore after the phone restarts.", { it.autoStartOnBootEnabled }, { r, v -> r.setAutoStartOnBootEnabled(v) }),
                    sw("Keep service running", "Turn touch capture back on automatically if the connection drops briefly.", { it.keepServiceEnabled }, { r, v -> r.setKeepServiceEnabled(v) }),
                ),
            ),
            SettingsSection(
                "Stopping", null,
                listOf(
                    sw("Stop when screen turns off", "Disable touch capture when the display goes off.", { it.stopOnScreenOffEnabled }, { r, v -> r.setStopOnScreenOffEnabled(v) }),
                    sw("Stop by holding power", "Long-press the power button to stop touch capture.", { it.holdPowerStopEnabled }, { r, v -> r.setHoldPowerStopEnabled(v) }),
                    sw("Disconnect when stopping", "Also close the ADB connection when you press Stop.", { it.stopAlsoDisconnects }, { r, v -> r.setStopAlsoDisconnects(v) }),
                    ActionSetting(
                        title = "Emergency stop", description = "Stop capture and disconnect ADB immediately.", buttonLabel = "Stop now", destructive = true,
                        onClick = { ctx ->
                            RuntimeActions(ctx.container).emergencyStop()
                            toast(ctx.fragment, R.string.settings_emergency_done)
                        },
                    ),
                ),
            ),
            SettingsSection(
                "Android integration", "Open the matching Android settings page.",
                listOf(
                    ActionSetting(
                        "Notification settings", "Control the service notification.", "Open",
                        onClick = { ctx ->
                            openSettings(
                                ctx.fragment,
                                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.fragment.requireContext().packageName),
                            )
                        },
                    ),
                    ActionSetting(
                        "Battery optimization", "Set Touchpad to \"Unrestricted\" so Android does not stop it in the background.", "Open",
                        badge = BadgeKind.RECOMMENDED,
                        onClick = { ctx ->
                            openSettings(
                                ctx.fragment,
                                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                                appDetails(ctx.fragment),
                            )
                        },
                    ),
                    ActionSetting(
                        "Accessibility settings", "Enable or disable the Touchpad service.", "Open",
                        onClick = { ctx -> openSettings(ctx.fragment, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    ),
                    ActionSetting(
                        "App info", "Permissions, storage and restricted-settings access.", "Open",
                        onClick = { ctx -> openSettings(ctx.fragment, appDetails(ctx.fragment)) },
                    ),
                ),
            ),
        ),
    )

    private fun updatesCategory() = SettingsCategory(
        UPDATES, R.string.cat_updates_title, R.string.cat_updates_desc, R.drawable.ic_ui_refresh,
        listOf(
            SettingsSection(
                "Status", null,
                listOf(
                    InfoSetting("Installed version", value = { BuildConfig.VERSION_NAME }),
                    ActionSetting(
                        "Check for updates", "See whether a newer version is available and install it.", "Check",
                        onClick = { ctx -> ctx.fragment.startActivity(Intent(ctx.fragment.requireContext(), UpdateActivity::class.java)) },
                    ),
                ),
            ),
            SettingsSection(
                "Update source", "Where updates come from and how they are installed.",
                listOf(
                    PrefDropdownSetting(
                        "Update channel", "Stable releases are tested; CI builds follow every push.",
                        options = UpdateChannel.values().map { it.label },
                        current = { UpdatePrefs(it).channel.ordinal },
                        onSelect = { c, i -> UpdatePrefs(c).channel = UpdateChannel.values()[i.coerceIn(0, UpdateChannel.values().size - 1)] },
                    ),
                    PrefDropdownSetting(
                        "Installer", "Shizuku installs without the system prompt.",
                        options = UpdateInstallerType.values().map { it.label },
                        current = { UpdatePrefs(it).installer.ordinal },
                        onSelect = { c, i ->
                            val type = UpdateInstallerType.values()[i.coerceIn(0, UpdateInstallerType.values().size - 1)]
                            UpdatePrefs(c).installer = type
                            if (type == UpdateInstallerType.SHIZUKU && !ShizukuShell.isReady()) {
                                if (ShizukuShell.isRunning()) {
                                    runCatching { Shizuku.requestPermission(4202) }
                                } else {
                                    Toast.makeText(c, R.string.shizuku_not_running, Toast.LENGTH_LONG).show()
                                }
                            }
                        },
                    ),
                    PrefDropdownSetting(
                        "Check interval", "How often the app looks for updates when it opens.",
                        options = CheckInterval.values().map { it.label },
                        current = { UpdatePrefs(it).interval.ordinal },
                        onSelect = { c, i -> UpdatePrefs(c).interval = CheckInterval.values()[i.coerceIn(0, CheckInterval.values().size - 1)] },
                    ),
                ),
            ),
        ),
    )

    private fun advancedCategory() = SettingsCategory(
        ADVANCED, R.string.cat_advanced_title, R.string.cat_advanced_desc, R.drawable.ic_ui_code,
        listOf(
            SettingsSection(
                "Backend", null,
                listOf(
                    slider(
                        "Synchronization interval", "How often the app syncs with the ADB backend. The backend uses 50–500 ms; lower is tighter but uses more CPU.",
                        { it.syncIntervalMs }, 50, 500, "ms", { r, v -> r.setSyncIntervalMs(v) },
                    ),
                    InfoSetting(
                        "Local endpoint",
                        value = { ctx ->
                            val endpoint = ctx.repo.endpointConfig.value
                            "${endpoint.host}:${endpoint.port}"
                        },
                    ),
                ),
            ),
            SettingsSection(
                "Shell daemon", "Experimental helper process that performs privileged input.",
                listOf(
                    ActionSetting("Launch daemon", "Start the shell daemon over ADB.", "Launch", badge = BadgeKind.EXPERIMENTAL, onClick = { ctx ->
                        daemonCommand(ctx) { it.container.launchExperimentalShellDaemon() }
                    }),
                    ActionSetting("Ping daemon", "Check that the daemon answers.", "Ping", badge = BadgeKind.EXPERIMENTAL, onClick = { ctx ->
                        daemonCommand(ctx) { it.container.pingExperimentalShellDaemon() }
                    }),
                    ActionSetting("Query device state", "Ask the daemon for ground-truth display state.", "Query", badge = BadgeKind.EXPERIMENTAL, onClick = { ctx ->
                        daemonCommand(ctx) { it.container.queryExperimentalShellDaemonGroundTruth() }
                    }),
                    ActionSetting(
                        "Stop daemon", "Shut the daemon down.", "Stop", destructive = true, badge = BadgeKind.EXPERIMENTAL,
                        confirmMessage = "Stop the shell daemon? Some features stop working until it is launched again.",
                        onClick = { ctx -> daemonCommand(ctx) { it.container.stopExperimentalShellDaemon() } },
                    ),
                ),
            ),
            SettingsSection(
                "Diagnostics", null,
                listOf(
                    sw("Debug overlay", "Show a diagnostic overlay while touch capture is active.", { it.debugOverlayEnabled }, { r, v -> r.setDebugOverlayEnabled(v) }, badge = BadgeKind.EXPERIMENTAL),
                ),
            ),
            SettingsSection(
                "Advanced gesture parameters", "Low-level tuning. The defaults suit most devices.",
                listOf(
                    num(
                        "Drag release inertia", "Momentum kept after releasing a drag. 0 disables.", { it.dragFlickKickMs }, nonNegativeInt("ms"),
                        { r, v -> r.setDragFlickKickMs(v.toInt()) },
                    ),
                    num(
                        "Double-click guard", "Ignore a second click that arrives sooner than this.", { it.doubleClickGuardMs }, nonNegativeInt("ms"),
                        { r, v -> r.setDoubleClickGuardMs(v.toInt()) },
                    ),
                    num(
                        "Two-finger scroll grace", "Movement allowed before a two-finger scroll starts.", { it.twoFingerScrollGraceMs }, nonNegativeInt("px"),
                        { r, v -> r.setTwoFingerScrollGraceMs(v.toInt()) },
                    ),
                ),
            ),
        ),
    )

    private fun configurationCategory() = SettingsCategory(
        CONFIGURATION, R.string.cat_configuration_title, R.string.cat_configuration_desc, R.drawable.ic_ui_description,
        listOf(
            SettingsSection(
                "Backup", "Settings are saved as a readable .ini file.",
                listOf(
                    ActionSetting("Export settings", "Save the current configuration to a file.", "Export", onClick = { it.configIo.exportConfig() }),
                    ActionSetting(
                        "Import settings", "Load a configuration file. Invalid or unknown entries are skipped.", "Import",
                        onClick = { it.configIo.importConfig() },
                    ),
                ),
            ),
            SettingsSection(
                "Reset", null,
                listOf(
                    ActionSetting(
                        title = "Reset all settings", description = "Restore every setting to its default. Cursor calibration is kept.",
                        buttonLabel = "Reset", destructive = true,
                        confirmMessage = "Reset all settings to their defaults? This cannot be undone.",
                        onClick = { ctx ->
                            SettingsDefaults.resetAll(ctx.repo)
                            toast(ctx.fragment, R.string.settings_reset_done)
                        },
                    ),
                ),
            ),
            SettingsSection(
                "About", null,
                listOf(
                    InfoSetting("App version", value = { ctx -> appVersion(ctx.fragment.requireContext()) }),
                    InfoSetting("Device", value = { "${Build.MANUFACTURER} ${Build.MODEL}" }),
                    InfoSetting("Android", value = { "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})" }),
                    ActionSetting(
                        "Setup guide", "Read the full documentation.", "Open",
                        onClick = { ctx -> ctx.fragment.startActivity(Intent(ctx.fragment.requireContext(), HelpActivity::class.java)) },
                    ),
                ),
            ),
        ),
    )

    // ---- Helpers ------------------------------------------------------------------------------

    private fun toast(fragment: Fragment, res: Int) {
        fragment.context?.let { Toast.makeText(it, res, Toast.LENGTH_SHORT).show() }
    }

    private fun appDetails(fragment: Fragment) = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", fragment.requireContext().packageName, null),
    )

    private fun openSettings(fragment: Fragment, vararg candidates: Intent) {
        for (intent in candidates) {
            try {
                fragment.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // fall through to next candidate
            } catch (_: SecurityException) {
                // fall through to next candidate
            }
        }
        toast(fragment, R.string.fix_settings_unavailable)
    }

    private fun daemonCommand(ctx: SettingsActionContext, block: suspend (SettingsActionContext) -> String) {
        val fragment = ctx.fragment
        fragment.viewLifecycleOwner.lifecycleScope.launch {
            val message = runCatching { block(ctx) }.getOrElse { it.message ?: "Failed" }
            val context = fragment.context ?: return@launch
            MaterialAlertDialogBuilder(context)
                .setTitle(R.string.settings_daemon_result_title)
                .setMessage(message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
    }

    private fun appVersion(context: Context): String = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${info.longVersionCode})"
    }.getOrDefault("—")
}
