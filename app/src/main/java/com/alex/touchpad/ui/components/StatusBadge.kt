package com.alex.touchpad.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.Gravity
import androidx.annotation.ColorRes
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.alex.touchpad.R
import com.google.android.material.textview.MaterialTextView

/** Every visual state a badge can show. Background drawables and colours are shared resources. */
enum class BadgeKind(
    @DrawableRes val background: Int,
    @ColorRes val foreground: Int,
    @DrawableRes val icon: Int?,
    @StringRes val defaultLabel: Int,
) {
    SUCCESS(R.drawable.badge_success, R.color.badge_success_fg, R.drawable.ic_ui_check, R.string.badge_success),
    WARNING(R.drawable.badge_warning, R.color.badge_warning_fg, R.drawable.ic_ui_warning, R.string.badge_warning),
    ERROR(R.drawable.badge_error, R.color.badge_error_fg, R.drawable.ic_ui_error, R.string.badge_error),
    INFO(R.drawable.badge_info, R.color.badge_info_fg, R.drawable.ic_ui_info, R.string.badge_info),
    NEUTRAL(R.drawable.badge_neutral, R.color.badge_neutral_fg, null, R.string.badge_neutral),
    ACTIVE(R.drawable.badge_active, R.color.badge_active_fg, R.drawable.ic_ui_dot, R.string.badge_active),
    INACTIVE(R.drawable.badge_inactive, R.color.badge_inactive_fg, R.drawable.ic_ui_dot, R.string.badge_inactive),
    PENDING(R.drawable.badge_neutral, R.color.badge_neutral_fg, R.drawable.ic_ui_clock, R.string.badge_pending),
    REQUIRED(R.drawable.badge_info, R.color.badge_info_fg, null, R.string.badge_required),
    OPTIONAL(R.drawable.badge_neutral, R.color.badge_neutral_fg, null, R.string.badge_optional),
    RECOMMENDED(R.drawable.badge_success, R.color.badge_success_fg, R.drawable.ic_ui_star, R.string.badge_recommended),
    EXPERIMENTAL(R.drawable.badge_warning, R.color.badge_warning_fg, R.drawable.ic_ui_lightbulb, R.string.badge_experimental),
    ;

    /** Drawable resource of the circular icon background that matches this kind's colour family. */
    @DrawableRes
    fun discBackground(): Int = when (this) {
        SUCCESS, RECOMMENDED -> R.drawable.bg_icon_circle_success
        WARNING, EXPERIMENTAL -> R.drawable.bg_icon_circle_warning
        ERROR -> R.drawable.bg_icon_circle_error
        INFO, REQUIRED -> R.drawable.bg_icon_circle_info
        ACTIVE -> R.drawable.bg_icon_circle_active
        INACTIVE -> R.drawable.bg_icon_circle_inactive
        NEUTRAL, PENDING, OPTIONAL -> R.drawable.bg_icon_circle_neutral
    }
}

/**
 * A pill-shaped status label. Background, text colour and leading vector icon all come from [BadgeKind],
 * so the same drawables are reused everywhere (no per-screen colour logic and no emoji).
 */
class StatusBadge @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : MaterialTextView(context, attrs, defStyleAttr) {

    var kind: BadgeKind = BadgeKind.NEUTRAL
        private set

    private val density = resources.displayMetrics.density

    init {
        setTextAppearance(R.style.TextAppearance_Touchpad_Badge)
        gravity = Gravity.CENTER_VERTICAL
        maxLines = 1
        compoundDrawablePadding = (4 * density).toInt()
        setBadge(BadgeKind.NEUTRAL, text?.toString())
    }

    /** Shows [newKind]; [label] defaults to the kind's standard wording. */
    fun setBadge(newKind: BadgeKind, label: CharSequence? = null) {
        kind = newKind
        text = label?.takeIf { it.isNotEmpty() } ?: context.getString(newKind.defaultLabel)
        setBackgroundResource(newKind.background)
        val color = ContextCompat.getColor(context, newKind.foreground)
        setTextColor(color)
        val icon = newKind.icon?.let { AppCompatResources.getDrawable(context, it)?.mutate() }
        if (icon != null) {
            val size = (14 * density).toInt()
            icon.setBounds(0, 0, size, size)
            DrawableCompat.setTint(icon, color)
            setCompoundDrawablesRelative(icon, null, null, null)
            setPaddingRelative((8 * density).toInt(), (3 * density).toInt(), (10 * density).toInt(), (3 * density).toInt())
        } else {
            setCompoundDrawablesRelative(null, null, null, null)
            setPaddingRelative((10 * density).toInt(), (3 * density).toInt(), (10 * density).toInt(), (3 * density).toInt())
        }
    }
}
