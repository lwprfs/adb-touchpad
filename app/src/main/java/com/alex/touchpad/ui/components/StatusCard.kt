package com.alex.touchpad.ui.components

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.ImageViewCompat
import android.content.res.ColorStateList
import com.alex.touchpad.R
import com.google.android.material.card.MaterialCardView

/**
 * A card with a status header (leading icon or step number, title, subtitle, badge) and a content area.
 * Children declared in XML inside `<StatusCard>` are placed in the content area automatically.
 */
class StatusCard @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.materialCardViewStyle,
) : MaterialCardView(context, attrs, defStyleAttr) {

    private val leadingFrame: View
    private val leadingIcon: ImageView
    private val leadingNumber: TextView
    private val titleView: TextView
    private val subtitleView: TextView
    private val badgeView: StatusBadge
    private val contentContainer: LinearLayout
    private var inflated = false

    init {
        LayoutInflater.from(context).inflate(R.layout.view_status_card, this, true)
        leadingFrame = findViewById(R.id.statusCardLeadingFrame)
        leadingIcon = findViewById(R.id.statusCardLeadingIcon)
        leadingNumber = findViewById(R.id.statusCardLeadingNumber)
        titleView = findViewById(R.id.statusCardTitle)
        subtitleView = findViewById(R.id.statusCardSubtitle)
        badgeView = findViewById(R.id.statusCardBadge)
        contentContainer = findViewById(R.id.statusCardContent)
        inflated = true

        if (attrs != null) {
            val a = context.obtainStyledAttributes(attrs, R.styleable.StatusCard)
            a.getString(R.styleable.StatusCard_cardTitle)?.let { setTitle(it) }
            a.getString(R.styleable.StatusCard_cardSubtitle)?.let { setSubtitle(it) }
            a.recycle()
        }
    }

    override fun addView(child: View, index: Int, params: ViewGroup.LayoutParams) {
        if (!inflated || child.id == R.id.statusCardRoot) {
            super.addView(child, index, params)
            return
        }
        val lp = when (params) {
            is LinearLayout.LayoutParams -> params
            is ViewGroup.MarginLayoutParams -> LinearLayout.LayoutParams(params)
            else -> LinearLayout.LayoutParams(params)
        }
        contentContainer.addView(child, index, lp)
        contentContainer.isVisible = true
    }

    fun setTitle(text: CharSequence) {
        titleView.text = text
    }

    fun setSubtitle(text: CharSequence?) {
        subtitleView.text = text
        subtitleView.isVisible = !text.isNullOrEmpty()
    }

    fun setBadge(kind: BadgeKind?, label: CharSequence? = null) {
        if (kind == null) {
            badgeView.isVisible = false
        } else {
            badgeView.setBadge(kind, label)
            badgeView.isVisible = true
        }
    }

    /** Shows a vector icon on a disc coloured for [kind]. */
    fun setLeadingIcon(@DrawableRes icon: Int, kind: BadgeKind) {
        leadingFrame.isVisible = true
        leadingFrame.setBackgroundResource(kind.discBackground())
        leadingNumber.isVisible = false
        leadingIcon.isVisible = true
        leadingIcon.setImageResource(icon)
        ImageViewCompat.setImageTintList(
            leadingIcon,
            ColorStateList.valueOf(ContextCompat.getColor(context, kind.foreground)),
        )
    }

    /** Step indicator: the step number, or a check mark once the step is [BadgeKind.SUCCESS]. */
    fun setStep(number: Int, kind: BadgeKind) {
        if (kind == BadgeKind.SUCCESS) {
            setLeadingIcon(R.drawable.ic_ui_check, kind)
            return
        }
        leadingFrame.isVisible = true
        leadingFrame.setBackgroundResource(kind.discBackground())
        leadingIcon.isVisible = false
        leadingNumber.isVisible = true
        leadingNumber.text = number.toString()
        leadingNumber.setTextColor(ContextCompat.getColor(context, kind.foreground))
    }

    fun hideLeading() {
        leadingFrame.isVisible = false
    }
}
