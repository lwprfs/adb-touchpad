package com.alex.touchpad.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.alex.touchpad.R
import com.alex.touchpad.settings.EdgeZones
import kotlin.math.max
import kotlin.math.min

/**
 * Settings-only screen preview. Amber strips are the edges that keep normal touch; the blue centre is
 * mouse-controlled. This view is never drawn over other apps.
 */
class SideZoneEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    private val density = resources.displayMetrics.density
    private val shortPx = min(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels).toFloat()
    private val longPx = max(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels).toFloat()

    private var landscape = false
    private var zones = EdgeZones()
    private val screenRect = RectF()
    private val edgeDrawable = ContextCompat.getDrawable(context, R.drawable.bg_edge_zone_preview)
    private val mouseDrawable = ContextCompat.getDrawable(context, R.drawable.bg_mouse_zone_preview)
    private val framePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        color = Color.parseColor("#57606A")
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
        isFakeBoldText = true
    }
    private val edgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#3E2C00")
        textAlign = Paint.Align.CENTER
        textSize = 10f * density
        isFakeBoldText = true
    }

    fun setPreview(isLandscape: Boolean, newZones: EdgeZones) {
        val changedShape = landscape != isLandscape
        landscape = isLandscape
        zones = newZones
        if (changedShape) {
            requestLayout()
        }
        invalidate()
    }

    /** Share of the screen that stays under mouse control with the current strips (0..100). */
    fun mouseAreaPercent(): Int {
        val fx = (1f - (zones.left + zones.right) / 100f).coerceIn(0f, 1f)
        val fy = (1f - (zones.top + zones.bottom) / 100f).coerceIn(0f, 1f)
        return (fx * fy * 100f).toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val available = MeasureSpec.getSize(widthMeasureSpec)
        val ratio = if (landscape) shortPx / longPx else longPx / shortPx
        val width = if (landscape) min(available, (320 * density).toInt()) else min(available, (200 * density).toInt())
        setMeasuredDimension(width, (width * ratio).toInt())
    }

    override fun onDraw(canvas: Canvas) {
        val inset = 4f * density
        screenRect.set(inset, inset, width - inset, height - inset)
        val l = screenRect.width() * zones.left / 100f
        val r = screenRect.width() * zones.right / 100f
        val t = screenRect.height() * zones.top / 100f
        val b = screenRect.height() * zones.bottom / 100f

        mouseDrawable?.setBounds(screenRect.left.toInt(), screenRect.top.toInt(), screenRect.right.toInt(), screenRect.bottom.toInt())
        mouseDrawable?.draw(canvas)
        fun edge(left: Float, top: Float, right: Float, bottom: Float) {
            if (right - left < 1f || bottom - top < 1f) return
            edgeDrawable?.setBounds(left.toInt(), top.toInt(), right.toInt(), bottom.toInt())
            edgeDrawable?.draw(canvas)
        }
        edge(screenRect.left, screenRect.top, screenRect.left + l, screenRect.bottom)
        edge(screenRect.right - r, screenRect.top, screenRect.right, screenRect.bottom)
        edge(screenRect.left, screenRect.top, screenRect.right, screenRect.top + t)
        edge(screenRect.left, screenRect.bottom - b, screenRect.right, screenRect.bottom)
        canvas.drawRoundRect(screenRect, 6f * density, 6f * density, framePaint)

        canvas.drawText("${mouseAreaPercent()}%", screenRect.centerX(), screenRect.centerY(), textPaint)
        if (t > 14f * density) canvas.drawText("${zones.top}%", screenRect.centerX(), screenRect.top + t / 2f + 4f * density, edgeTextPaint)
        if (b > 14f * density) canvas.drawText("${zones.bottom}%", screenRect.centerX(), screenRect.bottom - b / 2f + 4f * density, edgeTextPaint)
        if (l > 22f * density) canvas.drawText("${zones.left}%", screenRect.left + l / 2f, screenRect.centerY() + 24f * density, edgeTextPaint)
        if (r > 22f * density) canvas.drawText("${zones.right}%", screenRect.right - r / 2f, screenRect.centerY() + 24f * density, edgeTextPaint)
    }
}
