package com.alex.touchpad.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.alex.touchpad.R
import com.alex.touchpad.core.AppLog as Log
import com.alex.touchpad.core.FeedbackModule
import com.alex.touchpad.input.MouseButton
import com.alex.touchpad.settings.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * Floating touchpad: a small overlay window containing a draggable handle, the touch surface,
 * a mouse-wheel strip, left/right buttons and a toolbox button. The toolbox opens a compact panel (a second
 * small window next to the pad) with the categorised navigation actions. Only the windows' own areas are
 * captured; the rest of the screen keeps working with normal touch. The only full-screen layer is the dismiss
 * layer that exists while the toolbox is open or the screen is locked.
 */
class TouchpadWindowController(
    private val service: AccessibilityService,
    private val settings: SettingsRepository,
    private val feedback: FeedbackModule,
    private val host: Host,
) {
    interface Host {
        fun onPadMotion(event: MotionEvent)
        fun onMouseButton(button: MouseButton, down: Boolean)
        fun onScrollStripBegin()
        fun onScrollStripMove(dx: Float, dy: Float, eventTimeMs: Long)
        fun onScrollStripEnd()
    }

    private val windowManager = service.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val density = service.resources.displayMetrics.density
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var layoutJob: Job? = null
    private var resetPositionJob: Job? = null

    private var rootView: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var attached = false

    /**
     * Transparent full-screen layer under the pad. It exists only while the screen is locked or the toolbox is
     * open: it swallows finger touches (a touch while the toolbox is open just closes it and is not forwarded).
     */
    private var blockerView: View? = null
    private var blockerParams: WindowManager.LayoutParams? = null
    private var screenLocked = false

    /** The toolbox panel: its own small window placed next to the pad. */
    private var toolboxView: View? = null
    private var toolboxParams: WindowManager.LayoutParams? = null
    private var toolboxOpen = false
    private var padX: Int? = null
    private var padY: Int? = null
    private var bubbleX: Int? = null
    private var bubbleY: Int? = null
    private val gate = PassThroughGate()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val padGesture = GestureOwnership()
    private val vanish = Runnable { rootView?.animate()?.alpha(0f)?.setDuration(200L)?.start() }
    private val layoutPrefsListener =
        android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> uiScope.launch { rebuild() } }
    private var collapsed = false
    private var selectedCategory = NavCategory.NAVIGATION
    private var leftHeld = false
    private var rightHeld = false
    private var padView: View? = null
    @Volatile
    private var dragActive = false

    private data class LayoutKey(
        val widthPercent: Int,
        val heightPercent: Int,
        val opacityPercent: Int,
        val navBar: Boolean,
        val stripAlways: Boolean,
        val catNavigation: Boolean,
        val catMedia: Boolean,
        val catSystem: Boolean,
    )

    fun show() {
        if (layoutJob?.isActive == true) {
            return
        }
        NavLayout.prefs(service).registerOnSharedPreferenceChangeListener(layoutPrefsListener)
        layoutJob = uiScope.launch {
            combine(
                combine(
                    settings.windowWidthPercent,
                    settings.windowHeightPercent,
                    settings.windowOpacityPercent,
                ) { w, h, o -> Triple(w, h, o) },
                combine(settings.navBarEnabled, settings.navStripAlwaysVisible) { nav, strip -> nav to strip },
                settings.navCategoryNavigationEnabled,
                settings.navCategoryMediaEnabled,
                settings.navCategorySystemEnabled,
            ) { size, nav, c1, c2, c3 -> LayoutKey(size.first, size.second, size.third, nav.first, nav.second, c1, c2, c3) }
                .collect { rebuild() }
        }
        resetPositionJob = uiScope.launch {
            var first = true
            settings.windowPosX.collect { x ->
                if (first) {
                    first = false
                } else if (x < 0 && attached) {
                    // "Reset position" pressed in settings.
                    params = null
                    padX = null
                    padY = null
                    rebuild()
                }
            }
        }
    }

    /** True only while the pad/bubble window is really attached to the window manager. */
    fun isAttached(): Boolean = attached

    fun hide() {
        NavLayout.prefs(service).unregisterOnSharedPreferenceChangeListener(layoutPrefsListener)
        layoutJob?.cancel()
        layoutJob = null
        resetPositionJob?.cancel()
        resetPositionJob = null
        releaseHeldButtons()
        removeWindow()
        mainHandler.removeCallbacksAndMessages(null)
    }

    fun destroy() {
        hide()
        gate.invalidate()
        mainHandler.removeCallbacksAndMessages(null)
        uiScope.cancel()
    }

    /** Screen rectangles of our touchable windows (pad and toolbox), for the pass-through decision. */
    private fun windowRects(): List<HitRect> {
        val out = ArrayList<HitRect>(2)
        val root = rootView
        val lp = params
        if (root != null && lp != null) {
            out += HitRect(lp.x, lp.y, lp.x + (root.width.takeIf { it > 0 } ?: lp.width), lp.y + (root.height.takeIf { it > 0 } ?: root.measuredHeight.takeIf { it > 0 } ?: windowHeightFallback(lp)))
        }
        val tool = toolboxView
        val tlp = toolboxParams
        if (tool != null && tlp != null) {
            out += HitRect(tlp.x, tlp.y, tlp.x + (tool.width.takeIf { it > 0 } ?: tlp.width), tlp.y + (tool.height.takeIf { it > 0 } ?: tool.measuredHeight))
        }
        return out
    }

    private fun windowHeightFallback(lp: WindowManager.LayoutParams): Int = if (lp.height > 0) lp.height else 0

    /**
     * Lets the injected virtual mouse reach the app underneath, but only when it has to: our windows ignore
     * input for a short moment if (and only if) the cursor is over one of them (or the full-screen layer exists).
     * A finger already down keeps its gesture; a wheel event never makes the pad untouchable under a live pad
     * gesture. Restoration is token-checked, so an old timer cannot touch a rebuilt window.
     * Returns true when the windows were just changed and the caller should wait briefly.
     * Must be called on the main thread.
     */
    fun openPassThrough(cursorX: Float, cursorY: Float, kind: LandingKind): Boolean {
        if (rootView == null) return false
        if (!PassThroughPolicy.needed(kind, cursorX, cursorY, windowRects(), blockerView != null, padGesture.pointerCount)) {
            return false
        }
        val arm = gate.arm()
        if (arm.changed) applyTouchable(false)
        mainHandler.postDelayed({ onPassThroughTimeout(arm.token, arm.generation) }, PASS_THROUGH_MS)
        return arm.changed
    }

    private fun onPassThroughTimeout(token: Int, generation: Int) {
        if (gate.restore(token, generation)) applyTouchable(true)
    }

    /** Applies or clears FLAG_NOT_TOUCHABLE on every window we own, derived from the gate (single source of truth). */
    private fun applyTouchable(touchable: Boolean) {
        listOf(rootView to params, blockerView to blockerParams, toolboxView to toolboxParams).forEach { (view, lp) ->
            if (view == null || lp == null) return@forEach
            lp.flags = withTouchFlag(lp.flags, touchable)
            runCatching { windowManager.updateViewLayout(view, lp) }
        }
    }

    private fun withTouchFlag(flags: Int, touchable: Boolean): Int =
        if (touchable) flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        else flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE

    /** Flags for a window that is added while a pass-through may be active. */
    private fun initialFlags(base: Int): Int = withTouchFlag(base, touchable = !gate.active)

    private var leftLatched = false
    private var rightLatched = false

    fun isLatched(button: MouseButton): Boolean = when (button) {
        MouseButton.LEFT -> leftLatched
        MouseButton.RIGHT -> rightLatched
        MouseButton.MIDDLE -> false
    }

    private fun setLatched(button: MouseButton, latched: Boolean) {
        if (button == MouseButton.LEFT) leftLatched = latched else rightLatched = latched
    }

    /**
     * Adds the transparent full-screen layer if it is not there yet. It swallows every finger touch; while only
     * the toolbox (not the screen lock) is the reason for it, the first touch also closes the toolbox.
     * MATCH_PARENT overlays stay inside the system bars, so Home/notifications remain as a way out.
     */
    private fun ensureBlocker() {
        if (blockerView != null) return
        val view = View(service).apply {
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN && toolboxOpen && !screenLocked) {
                    closeToolbox()
                }
                true
            }
        }
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            initialFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE),
            PixelFormat.TRANSLUCENT,
        )
        runCatching {
            windowManager.addView(view, lp)
            blockerView = view
            blockerParams = lp
        }.onFailure { Log.w(TAG, "Failed to add screen lock layer", it) }
    }

    private fun removeBlocker() {
        blockerView?.let { runCatching { windowManager.removeView(it) } }
        blockerView = null
        blockerParams = null
    }

    // ---------------------------------------------------------------- toolbox

    /**
     * Opens the toolbox panel next to the pad. Z-order is dismiss layer < pad < panel, so when the dismiss
     * layer has to be created the pad window is re-added above it (not rebuilt: latched buttons stay).
     */
    private fun openToolbox() {
        if (toolboxOpen || collapsed) return
        val root = rootView ?: return
        val lp = params ?: return
        if (!attached) return
        toolboxOpen = true
        if (blockerView == null) {
            runCatching { windowManager.removeViewImmediate(root) }
            attached = false
            ensureBlocker()
            runCatching {
                windowManager.addView(root, lp)
                attached = true
            }.onFailure { Log.w(TAG, "Failed to re-add touchpad window", it) }
        }
        if (!attached || !addToolboxWindow()) {
            closeToolbox()
        }
    }

    /** Idempotent; safe from any touch path. Never touches the pad window itself (a finger may be on it). */
    private fun closeToolbox() {
        if (!toolboxOpen && toolboxView == null) return
        toolboxOpen = false
        toolboxView?.let { runCatching { windowManager.removeView(it) } }
        toolboxView = null
        toolboxParams = null
        if (!screenLocked) removeBlocker()
    }

    private fun toggleToolbox() {
        if (toolboxOpen) closeToolbox() else openToolbox()
    }

    /** If a pad-surface touch arrives while the toolbox is open, that touch only dismisses it. */
    private fun dismissToolboxIfOpen(): Boolean {
        if (!toolboxOpen) return false
        closeToolbox()
        return true
    }

    private fun addToolboxWindow(): Boolean {
        val padLp = params ?: return false
        val padRoot = rootView ?: return false
        val panel = buildToolboxPanel()
        panel.alpha = settings.windowOpacityPercent.value / 100f
        val bounds = screenBounds()
        val width = padLp.width.takeIf { it > 0 } ?: padRoot.width
        panel.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val panelHeight = panel.measuredHeight
        val gap = fixed(6f)
        val padHeight = padRoot.height.takeIf { it > 0 } ?: padRoot.measuredHeight
        val above = padLp.y - panelHeight - gap
        val below = padLp.y + padHeight + gap
        val y = when {
            above >= 0 -> above
            below + panelHeight <= bounds.height() -> below
            else -> clamp(below, 0, max(0, bounds.height() - panelHeight))
        }
        val lp = WindowManager.LayoutParams(
            width,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            initialFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            ),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = TOOLBOX_WINDOW_TITLE
            x = clamp(padLp.x, 0, max(0, bounds.width() - width))
            this.y = y
        }
        return runCatching {
            windowManager.addView(panel, lp)
            toolboxView = panel
            toolboxParams = lp
            true
        }.getOrElse {
            Log.w(TAG, "Failed to add toolbox window", it)
            false
        }
    }

    private fun buildToolboxPanel(): LinearLayout {
        val context: Context = service
        val categories = enabledCategories()
        if (selectedCategory !in categories && categories.isNotEmpty()) selectedCategory = categories.first()
        val panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_floating_toolbar)
            val inner = scaled(4f)
            setPadding(inner, inner, inner, inner)
            contentDescription = context.getString(R.string.toolbox_title)
        }
        val chipHeight = max(scaled(26f), fixed(24f))
        val headerRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val chips = mutableListOf<Pair<NavCategory, TextView>>()
        val actionRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }

        fun fillActions() {
            actionRow.removeAllViews()
            NavLayout.ordered(service, selectedCategory).filter { NavLayout.isShown(service, it) }.forEach { action ->
                actionRow.addView(navButton(context, action, closeAfter = true), LinearLayout.LayoutParams(0, max(scaled(40f), fixed(32f)), 1f))
            }
            chips.forEach { (cat, chip) -> chip.isSelected = cat == selectedCategory }
        }

        if (categories.size > 1) {
            categories.forEach { category ->
                val chip = TextView(context).apply {
                    text = context.getString(category.labelRes)
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, max(scaled(11f).toFloat(), fixed(9f).toFloat()))
                    setBackgroundResource(R.drawable.bg_nav_chip)
                    setOnClickListener {
                        selectedCategory = category
                        fillActions()
                    }
                }
                chips += category to chip
                val chipLp = LinearLayout.LayoutParams(0, chipHeight, 1f)
                chipLp.marginEnd = scaled(3f)
                headerRow.addView(chip, chipLp)
            }
        } else {
            // Single category: a title instead of a one-item tab row, keeps the close button aligned.
            val title = TextView(context).apply {
                text = context.getString(R.string.toolbox_title)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER_VERTICAL
                setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, max(scaled(12f).toFloat(), fixed(10f).toFloat()))
            }
            headerRow.addView(title, LinearLayout.LayoutParams(0, chipHeight, 1f))
        }
        val close = ImageView(context).apply {
            setImageResource(R.drawable.ic_ui_close)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setBackgroundResource(R.drawable.bg_nav_button)
            contentDescription = context.getString(R.string.toolbox_close)
            val p = scaled(4f)
            setPadding(p, p, p, p)
            setOnClickListener { closeToolbox() }
        }
        headerRow.addView(close, LinearLayout.LayoutParams(chipHeight + scaled(8f), chipHeight))
        panel.addView(headerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        fillActions()
        val actionLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        actionLp.topMargin = scaled(3f)
        panel.addView(actionRow, actionLp)
        return panel
    }

    /** Visual drag-mode indicator; safe to call from any thread. */
    fun setDragActive(active: Boolean) {
        dragActive = active
        val pad = padView ?: return
        pad.post {
            pad.setBackgroundResource(if (active) R.drawable.bg_pad_surface_drag else R.drawable.bg_pad_surface)
        }
    }

    fun onConfigurationChanged(@Suppress("UNUSED_PARAMETER") newConfig: Configuration) {
        if (attached) {
            rebuild()
        }
    }

    // ---------------------------------------------------------------- build

    private fun scaled(dp: Float): Int {
        val scale = settings.windowWidthPercent.value / 100f
        return (dp * density * scale).toInt().coerceAtLeast(1)
    }

    private fun fixed(dp: Float): Int = (dp * density).toInt().coerceAtLeast(1)

    private fun screenBounds(): Rect {
        return runCatching { windowManager.currentWindowMetrics.bounds }
            .getOrDefault(Rect(0, 0, service.resources.displayMetrics.widthPixels, service.resources.displayMetrics.heightPixels))
    }

    private fun bottomInset(): Int {
        return runCatching {
            windowManager.currentWindowMetrics.windowInsets
                .getInsets(WindowInsets.Type.systemBars()).bottom
        }.getOrDefault(0)
    }

    private fun rebuild() {
        releaseHeldButtons()
        removeWindow()

        val bounds = screenBounds()
        val margin = fixed(6f)
        val windowWidth = if (collapsed) {
            fixed(BUBBLE_DP)
        } else {
            min(scaled(WINDOW_BASE_WIDTH_DP), bounds.width() - (margin * 2)).coerceAtLeast(fixed(96f))
        }
        val view = if (collapsed) buildBubble() else buildView(windowWidth)
        view.alpha = settings.windowOpacityPercent.value / 100f
        view.measure(
            View.MeasureSpec.makeMeasureSpec(windowWidth, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val windowHeight = if (collapsed) windowWidth else view.measuredHeight

        val layoutParams = WindowManager.LayoutParams(
            windowWidth,
            if (collapsed) windowWidth else ViewGroup.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            initialFlags(
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            ),
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = WINDOW_TITLE
        }

        val savedX = settings.windowPosX.value
        val savedY = settings.windowPosY.value
        val homeX = padX ?: if (savedX >= 0) savedX else (bounds.width() - windowWidth) / 2
        val homeY = padY ?: if (savedY >= 0) savedY else bounds.height() - bottomInset() - windowHeight - fixed(16f)
        val startX = if (collapsed) bubbleX ?: (bounds.width() - windowWidth - margin) else homeX
        val startY = if (collapsed) bubbleY ?: (bounds.height() / 2) else homeY
        layoutParams.x = clamp(startX, 0, max(0, bounds.width() - windowWidth))
        layoutParams.y = clamp(startY, 0, max(0, bounds.height() - windowHeight))

        if (screenLocked) ensureBlocker()
        runCatching {
            windowManager.addView(view, layoutParams)
            rootView = view
            params = layoutParams
            attached = true
        }.onFailure { error ->
            Log.w(TAG, "Failed to add touchpad window", error)
        }
    }

    /** Removes every window we own and invalidates pending pass-through timers. Idempotent. */
    private fun removeWindow() {
        val view = rootView
        view?.removeCallbacks(vanish)
        gate.invalidate()
        padGesture.reset()
        toolboxOpen = false
        toolboxView?.let { runCatching { windowManager.removeView(it) } }
        toolboxView = null
        toolboxParams = null
        if (attached && view != null) {
            runCatching { windowManager.removeView(view) }
                .onFailure { error -> Log.w(TAG, "Failed to remove touchpad window", error) }
        }
        removeBlocker()
        attached = false
        rootView = null
        params = null
    }

    /** Collapsed state: a round bubble. Drag to move, tap to reopen. */
    private fun buildBubble(): LinearLayout {
        padView = null
        val root = LinearLayout(service).apply {
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_pad_bubble)
            contentDescription = service.getString(R.string.pad_collapse_description)
        }
        val icon = ImageView(service).apply {
            setImageResource(R.drawable.ic_pad_expand)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        root.addView(icon, LinearLayout.LayoutParams(fixed(26f), fixed(26f)))
        root.setOnTouchListener(handleTouchListener {
            collapsed = false
            rebuild()
        })
        return root
    }

    private fun buildView(windowWidth: Int): LinearLayout {
        val context: Context = service
        val pad = scaled(6f)
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_pad_window)
            setPadding(pad, pad, pad, pad)
        }

        // ---- handle (drag to move) + collapse button
        val handleHeight = max(scaled(32f), fixed(28f))
        val handleRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val grip = ImageView(context).apply {
            setImageResource(R.drawable.ic_pad_grip)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setBackgroundResource(R.drawable.bg_pad_handle)
            contentDescription = context.getString(R.string.pad_handle_description)
            setOnTouchListener(handleTouchListener())
        }
        handleRow.addView(grip, LinearLayout.LayoutParams(0, handleHeight, 1f))
        fun headerButton(icon: Int, description: Int, onClick: () -> Unit) {
            val button = ImageView(context).apply {
                setImageResource(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setBackgroundResource(R.drawable.bg_nav_button)
                contentDescription = context.getString(description)
                setPadding(scaled(4f), scaled(4f), scaled(4f), scaled(4f))
                setOnClickListener { onClick() }
            }
            val lp = LinearLayout.LayoutParams(handleHeight + scaled(10f), handleHeight)
            lp.marginStart = scaled(4f)
            handleRow.addView(button, lp)
        }
        if (settings.navBarEnabled.value && enabledCategories().isNotEmpty()) {
            headerButton(R.drawable.ic_ui_navigation, R.string.toolbox_open_description) { toggleToolbox() }
        }
        headerButton(if (screenLocked) R.drawable.ic_pad_locked else R.drawable.ic_pad_unlocked, R.string.pad_lock_description) {
            screenLocked = !screenLocked
            rebuild()
        }
        headerButton(R.drawable.ic_pad_collapse, R.string.pad_collapse_description) {
            collapsed = true
            rebuild()
        }
        root.addView(handleRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        // ---- pad + wheel strip
        val gap = scaled(4f)
        val stripWidth = max(scaled(34f), fixed(26f))
        val padWidth = windowWidth - (pad * 2) - stripWidth - gap
        val padHeight = (padWidth * PAD_ASPECT * (settings.windowHeightPercent.value / 100f)).toInt().coerceAtLeast(fixed(60f))
        val padRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val padView = PadView(context) { event ->
            // Ownership is fixed at ACTION_DOWN: a touch that only dismisses the toolbox is swallowed whole.
            val phase = touchPhase(event.actionMasked)
            val ownerAtDown = if (toolboxOpen) TouchOwner.CONSUMED else TouchOwner.PAD
            val dismissing = phase == TouchPhase.DOWN && dismissToolboxIfOpen()
            val owner = padGesture.onPhase(phase, ownerAtDown)
            if (owner != TouchOwner.PAD) {
                if (dismissing) feedback.onClick()
            } else {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (NavLayout.vanishEnabled(service)) {
                        rootView?.postDelayed(vanish, VANISH_DELAY_MS)
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> rootView?.let { root ->
                        root.removeCallbacks(vanish)
                        root.animate().alpha(settings.windowOpacityPercent.value / 100f).setDuration(150L).start()
                    }
                }
                host.onPadMotion(event)
            }
        }.apply {
            setBackgroundResource(if (dragActive) R.drawable.bg_pad_surface_drag else R.drawable.bg_pad_surface)
        }
        this.padView = padView
        padRow.addView(padView, LinearLayout.LayoutParams(0, padHeight, 1f))
        val strip = ScrollStripView(
            context,
            density,
            swallowDown = { dismissToolboxIfOpen() },
            onBegin = { host.onScrollStripBegin() },
            onMove = { dx, dy, time -> host.onScrollStripMove(dx, dy, time) },
            onEnd = { host.onScrollStripEnd() },
        ).apply { setBackgroundResource(R.drawable.bg_scroll_strip) }
        val stripLp = LinearLayout.LayoutParams(stripWidth, padHeight)
        stripLp.marginStart = gap
        padRow.addView(strip, stripLp)
        val padRowLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        padRowLp.topMargin = gap
        root.addView(padRow, padRowLp)

        // ---- left / right mouse buttons
        val buttonHeight = max(scaled(40f), fixed(30f))
        val buttonRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val left = mouseButton(context, MouseButton.LEFT, R.drawable.bg_mouse_button_left, R.drawable.ic_mouse_left, R.string.mouse_left_button)
        val right = mouseButton(context, MouseButton.RIGHT, R.drawable.bg_mouse_button_right, R.drawable.ic_mouse_right, R.string.mouse_right_button)
        buttonRow.addView(left, LinearLayout.LayoutParams(0, buttonHeight, 1f))
        val rightLp = LinearLayout.LayoutParams(0, buttonHeight, 1f)
        rightLp.marginStart = scaled(3f)
        buttonRow.addView(right, rightLp)
        val buttonRowLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        buttonRowLp.topMargin = gap
        root.addView(buttonRow, buttonRowLp)

        // ---- optional persistent navigation strip (off by default; the toolbox is the normal way in)
        if (settings.navBarEnabled.value && settings.navStripAlwaysVisible.value) {
            val categories = enabledCategories()
            if (categories.isNotEmpty()) {
                if (selectedCategory !in categories) {
                    selectedCategory = categories.first()
                }
                val navBox = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundResource(R.drawable.bg_floating_toolbar)
                    val inner = scaled(3f)
                    setPadding(inner, inner, inner, inner)
                }
                val chipRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                val actionRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                val chips = mutableListOf<Pair<NavCategory, TextView>>()

                fun fillActions() {
                    actionRow.removeAllViews()
                    NavLayout.ordered(service, selectedCategory).filter { NavLayout.isShown(service, it) }.forEach { action ->
                        actionRow.addView(navButton(context, action, closeAfter = false), LinearLayout.LayoutParams(0, max(scaled(38f), fixed(30f)), 1f))
                    }
                    chips.forEach { (cat, chip) -> chip.isSelected = cat == selectedCategory }
                }

                if (categories.size > 1) {
                    categories.forEach { category ->
                        val chip = TextView(context).apply {
                            text = context.getString(category.labelRes)
                            gravity = Gravity.CENTER
                            setTextColor(Color.WHITE)
                            setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, max(scaled(11f).toFloat(), fixed(9f).toFloat()))
                            setBackgroundResource(R.drawable.bg_nav_chip)
                            setOnClickListener {
                                selectedCategory = category
                                fillActions()
                            }
                        }
                        chips += category to chip
                        val lp = LinearLayout.LayoutParams(0, max(scaled(24f), fixed(20f)), 1f)
                        lp.marginEnd = scaled(3f)
                        chipRow.addView(chip, lp)
                    }
                    navBox.addView(chipRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                }
                fillActions()
                val actionLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                actionLp.topMargin = scaled(3f)
                navBox.addView(actionRow, actionLp)
                val navLp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                navLp.topMargin = gap
                root.addView(navBox, navLp)
            }
        }
        return root
    }

    private fun enabledCategories(): List<NavCategory> = buildList {
        if (settings.navCategoryNavigationEnabled.value) add(NavCategory.NAVIGATION)
        if (settings.navCategoryMediaEnabled.value) add(NavCategory.MEDIA)
        if (settings.navCategorySystemEnabled.value) add(NavCategory.SYSTEM)
    }.filter { category -> NavAction.forCategory(category).any { NavLayout.isShown(service, it) } }

    private fun navButton(context: Context, action: NavAction, closeAfter: Boolean): ImageView {
        return ImageView(context).apply {
            setImageResource(action.iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setBackgroundResource(R.drawable.bg_nav_button)
            contentDescription = context.getString(action.labelRes)
            val p = scaled(7f)
            setPadding(p, p, p, p)
            val lpMargin = scaled(2f)
            (layoutParams as? ViewGroup.MarginLayoutParams)?.setMargins(lpMargin, 0, lpMargin, 0)
            setOnClickListener {
                feedback.onClick()
                NavActionExecutor.execute(service, action)
                // Auto-close: post so the panel is not removed from inside its own click dispatch.
                if (closeAfter) mainHandler.post { closeToolbox() }
            }
        }
    }

    private fun mouseButton(
        context: Context,
        button: MouseButton,
        backgroundRes: Int,
        iconRes: Int,
        descriptionRes: Int,
    ): ImageView {
        return ImageView(context).apply {
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            setBackgroundResource(backgroundRes)
            contentDescription = context.getString(descriptionRes)
            val p = scaled(5f)
            setPadding(p, p, p, p)
            var lastReleaseAt = 0L
            var unlatching = false
            var swallowed = false
            setOnTouchListener { v, event ->
                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
                    return@setOnTouchListener true
                }
                if (event.actionMasked == MotionEvent.ACTION_DOWN) swallowed = dismissToolboxIfOpen()
                if (swallowed) {
                    if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowed = false
                    return@setOnTouchListener true
                }
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        v.isPressed = true
                        if (isLatched(button)) {
                            // Single tap on a locked button lets go.
                            unlatching = true
                            setLatched(button, false)
                            v.isSelected = false
                            setHeld(button, false)
                        } else {
                            unlatching = false
                            if (event.eventTime - lastReleaseAt < DOUBLE_TAP_MS) {
                                setLatched(button, true)
                                v.isSelected = true
                            }
                            setHeld(button, true)
                        }
                        if (button == MouseButton.RIGHT) feedback.onRightClick() else feedback.onClick()
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        v.isPressed = false
                        if (!isLatched(button)) setHeld(button, false)
                        lastReleaseAt = if (unlatching) 0L else event.eventTime
                    }
                }
                true
            }
        }
    }

    private fun setHeld(button: MouseButton, down: Boolean) {
        when (button) {
            MouseButton.LEFT -> {
                if (leftHeld == down) return
                leftHeld = down
            }

            MouseButton.RIGHT -> {
                if (rightHeld == down) return
                rightHeld = down
            }

            MouseButton.MIDDLE -> Unit
        }
        host.onMouseButton(button, down)
    }

    private fun releaseHeldButtons() {
        leftLatched = false
        rightLatched = false
        if (leftHeld) setHeld(MouseButton.LEFT, false)
        if (rightHeld) setHeld(MouseButton.RIGHT, false)
    }

    // ---------------------------------------------------------------- moving the window

    private fun handleTouchListener(onTap: (() -> Unit)? = null): View.OnTouchListener {
        var moved = false
        val slop = android.view.ViewConfiguration.get(service).scaledTouchSlop
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        return View.OnTouchListener { _, event ->
            if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
                return@OnTouchListener true
            }
            val lp = params ?: return@OnTouchListener false
            val root = rootView ?: return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    // Moving the pad closes the toolbox; the pad window itself is untouched (a finger is on it).
                    dismissToolboxIfOpen()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                }

                MotionEvent.ACTION_MOVE -> {
                    if (kotlin.math.hypot(event.rawX - downRawX, event.rawY - downRawY) > slop) moved = true
                    if (!moved) return@OnTouchListener true
                    val bounds = screenBounds()
                    lp.x = clamp(startX + (event.rawX - downRawX).toInt(), 0, max(0, bounds.width() - root.width))
                    lp.y = clamp(startY + (event.rawY - downRawY).toInt(), 0, max(0, bounds.height() - root.height))
                    runCatching { windowManager.updateViewLayout(root, lp) }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (collapsed) {
                        bubbleX = lp.x
                        bubbleY = lp.y
                        if (!moved && event.actionMasked == MotionEvent.ACTION_UP) onTap?.invoke()
                    } else if (moved) {
                        padX = lp.x
                        padY = lp.y
                        settings.setWindowPosition(lp.x, lp.y)
                    }
                }
            }
            true
        }
    }

    private fun touchPhase(actionMasked: Int): TouchPhase = when (actionMasked) {
        MotionEvent.ACTION_DOWN -> TouchPhase.DOWN
        MotionEvent.ACTION_POINTER_DOWN -> TouchPhase.POINTER_DOWN
        MotionEvent.ACTION_POINTER_UP -> TouchPhase.POINTER_UP
        MotionEvent.ACTION_UP -> TouchPhase.UP
        MotionEvent.ACTION_CANCEL -> TouchPhase.CANCEL
        else -> TouchPhase.MOVE
    }

    private fun clamp(value: Int, low: Int, high: Int): Int = max(low, min(value, high))

    // ---------------------------------------------------------------- custom views

    private class PadView(
        context: Context,
        private val onEvent: (MotionEvent) -> Unit,
    ) : View(context) {
        override fun onTouchEvent(event: MotionEvent): Boolean {
            // Events produced by our own virtual mouse must never be fed back into the engine.
            if (event.getToolType(event.actionIndex) == MotionEvent.TOOL_TYPE_MOUSE) {
                return true
            }
            parent?.requestDisallowInterceptTouchEvent(true)
            onEvent(event)
            return true
        }
    }

    private class ScrollStripView(
        context: Context,
        private val density: Float,
        private val swallowDown: () -> Boolean,
        private val onBegin: () -> Unit,
        private val onMove: (Float, Float, Long) -> Unit,
        private val onEnd: () -> Unit,
    ) : View(context) {
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(150, 255, 255, 255)
            strokeWidth = 2f * density
            strokeCap = Paint.Cap.ROUND
        }
        private var lastX = 0f
        private var lastY = 0f
        private var offset = 0f
        private val wheelIcon = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_mouse_wheel)
        private var active = false
        private var swallowed = false

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
                return true
            }
            if (event.actionMasked == MotionEvent.ACTION_DOWN) swallowed = swallowDown()
            if (swallowed) {
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) swallowed = false
                return true
            }
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    parent?.requestDisallowInterceptTouchEvent(true)
                    lastX = event.getX(0)
                    lastY = event.getY(0)
                    active = true
                    isPressed = true
                    onBegin()
                }

                MotionEvent.ACTION_MOVE -> if (active) {
                    val x = event.getX(0)
                    val y = event.getY(0)
                    val dx = x - lastX
                    val dy = y - lastY
                    lastX = x
                    lastY = y
                    offset += dy
                    onMove(dx, dy, event.eventTime)
                    invalidate()
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> if (active) {
                    active = false
                    isPressed = false
                    onEnd()
                }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return
            val spacing = 12f * density
            val cx = w / 2f
            val half = w * 0.28f
            var y = ((offset % spacing) + spacing) % spacing
            while (y < h) {
                val fade = 1f - (kotlin.math.abs(y - h / 2f) / (h / 2f)) * 0.75f
                tickPaint.alpha = (150 * fade).toInt().coerceIn(20, 150)
                canvas.drawLine(cx - half, y, cx + half, y, tickPaint)
                y += spacing
            }
            wheelIcon?.let { icon ->
                val size = min(w, 22f * density).toInt()
                val left = ((w - size) / 2f).toInt()
                val top = ((h - size) / 2f).toInt()
                icon.setBounds(left, top, left + size, top + size)
                icon.alpha = if (active) 255 else 170
                icon.draw(canvas)
            }
        }
    }

    private companion object {
        const val TAG = "TouchpadWindow"
        const val WINDOW_TITLE = "TouchpadFloatingWindow"
        const val TOOLBOX_WINDOW_TITLE = "TouchpadToolbox"
        const val WINDOW_BASE_WIDTH_DP = 330f
        const val PAD_ASPECT = 0.62f
        const val BUBBLE_DP = 56f
        const val VANISH_DELAY_MS = 1_500L
        const val PASS_THROUGH_MS = 300L
        const val DOUBLE_TAP_MS = 350L
    }
}
