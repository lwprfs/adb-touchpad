package com.alex.touchpad.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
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
 * a mouse-wheel strip, left/right buttons and a categorised navigation bar. Only the window's own
 * area is captured; the rest of the screen keeps working with normal touch.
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

    /** Transparent full-screen layer under the pad that swallows finger touches while locked. */
    private var blockerView: View? = null
    private var blockerParams: WindowManager.LayoutParams? = null
    private var screenLocked = false
    private var padX: Int? = null
    private var padY: Int? = null
    private var bubbleX: Int? = null
    private var bubbleY: Int? = null
    private var passThrough = false
    private val restoreTouch = Runnable { setPassThrough(false) }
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
                settings.navBarEnabled,
                settings.navCategoryNavigationEnabled,
                settings.navCategoryMediaEnabled,
                settings.navCategorySystemEnabled,
            ) { size, nav, c1, c2, c3 -> LayoutKey(size.first, size.second, size.third, nav, c1, c2, c3) }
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

    fun hide() {
        NavLayout.prefs(service).unregisterOnSharedPreferenceChangeListener(layoutPrefsListener)
        layoutJob?.cancel()
        layoutJob = null
        resetPositionJob?.cancel()
        resetPositionJob = null
        releaseHeldButtons()
        removeWindow()
    }

    fun destroy() {
        hide()
        uiScope.cancel()
    }

    /**
     * Lets the virtual mouse reach the app underneath: our windows ignore input for a moment, so a
     * click or scroll lands behind the touchpad. A finger already down keeps its gesture.
     * Returns true when the windows were just changed and the caller should wait briefly.
     */
    fun openPassThrough(): Boolean {
        val root = rootView ?: return false
        root.removeCallbacks(restoreTouch)
        val changed = !passThrough
        if (changed) setPassThrough(true)
        root.postDelayed(restoreTouch, PASS_THROUGH_MS)
        return changed
    }

    private fun setPassThrough(enabled: Boolean) {
        passThrough = enabled
        listOf(rootView to params, blockerView to blockerParams).forEach { (view, lp) ->
            if (view == null || lp == null) return@forEach
            lp.flags = if (enabled) {
                lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            } else {
                lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
            }
            runCatching { windowManager.updateViewLayout(view, lp) }
        }
    }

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

    private fun addBlocker() {
        if (!screenLocked) return
        val view = View(service).apply { setOnTouchListener { _, _ -> true } }
        // MATCH_PARENT overlays stay inside the system bars, so Home/notifications remain as a way out.
        val lp = WindowManager.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        )
        runCatching {
            windowManager.addView(view, lp)
            blockerView = view
            blockerParams = lp
        }.onFailure { Log.w(TAG, "Failed to add screen lock layer", it) }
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
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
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

        addBlocker()
        runCatching {
            windowManager.addView(view, layoutParams)
            rootView = view
            params = layoutParams
            attached = true
        }.onFailure { error ->
            Log.w(TAG, "Failed to add touchpad window", error)
        }
    }

    private fun removeWindow() {
        val view = rootView
        view?.removeCallbacks(restoreTouch)
        view?.removeCallbacks(vanish)
        passThrough = false
        if (attached && view != null) {
            runCatching { windowManager.removeView(view) }
                .onFailure { error -> Log.w(TAG, "Failed to remove touchpad window", error) }
        }
        blockerView?.let { runCatching { windowManager.removeView(it) } }
        blockerView = null
        blockerParams = null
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
        }.apply {
            setBackgroundResource(if (dragActive) R.drawable.bg_pad_surface_drag else R.drawable.bg_pad_surface)
        }
        this.padView = padView
        padRow.addView(padView, LinearLayout.LayoutParams(0, padHeight, 1f))
        val strip = ScrollStripView(
            context,
            density,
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

        // ---- categorised navigation
        if (settings.navBarEnabled.value) {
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
                        actionRow.addView(navButton(context, action), LinearLayout.LayoutParams(0, max(scaled(38f), fixed(30f)), 1f))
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

    private fun navButton(context: Context, action: NavAction): ImageView {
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
            setOnTouchListener { v, event ->
                if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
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

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE) {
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
        const val WINDOW_BASE_WIDTH_DP = 330f
        const val PAD_ASPECT = 0.62f
        const val BUBBLE_DP = 56f
        const val VANISH_DELAY_MS = 1_500L
        const val PASS_THROUGH_MS = 300L
        const val DOUBLE_TAP_MS = 350L
    }
}
