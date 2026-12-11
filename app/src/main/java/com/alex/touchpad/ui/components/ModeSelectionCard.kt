package com.alex.touchpad.ui.components

import android.content.Context
import android.content.res.ColorStateList
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.widget.ImageViewCompat
import com.alex.touchpad.R
import com.google.android.material.card.MaterialCardView

/** A big selectable card used to choose the operating mode. Selection is shown by colour, stroke and a check. */
class ModeSelectionCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle,
) : MaterialCardView(context, attrs, defStyleAttr) {

    private val icon: ImageView
    private val title: TextView
    private val description: TextView
    private val highlights: LinearLayout
    private val checkView: ImageView
    private var modeSelected = false

    init {
        LayoutInflater.from(context).inflate(R.layout.view_mode_card, this, true)
        icon = findViewById(R.id.modeCardIcon)
        title = findViewById(R.id.modeCardTitle)
        description = findViewById(R.id.modeCardDescription)
        highlights = findViewById(R.id.modeCardHighlights)
        checkView = findViewById(R.id.modeCardCheck)
        isClickable = true
        isFocusable = true
        applySelection()
    }

    fun bind(
        @DrawableRes iconRes: Int,
        @StringRes titleRes: Int,
        @StringRes descriptionRes: Int,
        highlightResIds: List<Int>,
    ) {
        icon.setImageResource(iconRes)
        title.setText(titleRes)
        description.setText(descriptionRes)
        highlights.removeAllViews()
        val density = resources.displayMetrics.density
        highlightResIds.forEach { res ->
            val row = TextView(context).apply {
                setText(res)
                setTextAppearance(R.style.TextAppearance_Touchpad_Caption)
                compoundDrawablePadding = (6 * density).toInt()
                gravity = android.view.Gravity.CENTER_VERTICAL
                val bullet = AppCompatResources.getDrawable(context, R.drawable.ic_ui_check)?.mutate()
                if (bullet != null) {
                    val size = (14 * density).toInt()
                    bullet.setBounds(0, 0, size, size)
                    DrawableCompat.setTint(bullet, ContextCompat.getColor(context, R.color.tp_primary))
                    setCompoundDrawablesRelative(bullet, null, null, null)
                }
            }
            highlights.addView(
                row,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { topMargin = (4 * density).toInt() },
            )
        }
    }

    fun setModeSelected(selected: Boolean) {
        modeSelected = selected
        applySelection()
    }

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else 0.55f
    }

    private fun applySelection() {
        isSelected = modeSelected
        val density = resources.displayMetrics.density
        if (modeSelected) {
            strokeWidth = (2 * density).toInt()
            strokeColor = ContextCompat.getColor(context, R.color.tp_primary)
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.tp_primary_container))
            checkView.setImageResource(R.drawable.ic_ui_check_circle)
            ImageViewCompat.setImageTintList(
                checkView,
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.tp_primary)),
            )
        } else {
            strokeWidth = (1 * density).toInt()
            strokeColor = ContextCompat.getColor(context, R.color.tp_outline)
            setCardBackgroundColor(ContextCompat.getColor(context, R.color.tp_card))
            checkView.setImageResource(R.drawable.bg_radio_ring)
            ImageViewCompat.setImageTintList(checkView, null)
        }
        stateDescription = context.getString(
            if (modeSelected) R.string.mode_state_selected else R.string.mode_state_not_selected,
        )
    }
}
