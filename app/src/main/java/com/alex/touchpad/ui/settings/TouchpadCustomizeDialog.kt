package com.alex.touchpad.ui.settings

import android.content.Context
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.alex.touchpad.R
import com.alex.touchpad.service.NavCategory
import com.alex.touchpad.service.NavLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** Show, hide and reorder the floating touchpad's buttons. Changes apply immediately. */
object TouchpadCustomizeDialog {
    fun show(context: Context) {
        val pad = (16 * context.resources.displayMetrics.density).toInt()
        val list = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
        }

        fun fill() {
            list.removeAllViews()
            list.addView(CheckBox(context).apply {
                setText(R.string.customize_vanish)
                isChecked = NavLayout.vanishEnabled(context)
                setOnCheckedChangeListener { _, checked -> NavLayout.setVanishEnabled(context, checked) }
            })
            NavCategory.values().forEach { category ->
                list.addView(TextView(context).apply {
                    setText(category.labelRes)
                    setTextAppearance(R.style.TextAppearance_Touchpad_BodyStrong)
                    setPadding(0, pad, 0, 0)
                })
                NavLayout.ordered(context, category).forEach { action ->
                    val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
                    val check = CheckBox(context).apply {
                        setText(action.labelRes)
                        isChecked = NavLayout.isShown(context, action)
                        setOnCheckedChangeListener { _, checked -> NavLayout.setShown(context, action, checked) }
                    }
                    row.addView(check, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                    listOf("↑" to -1, "↓" to 1).forEach { (label, offset) ->
                        val button = Button(context, null, android.R.attr.borderlessButtonStyle).apply {
                            text = label
                            setOnClickListener {
                                NavLayout.move(context, action, offset)
                                fill()
                            }
                        }
                        row.addView(button, LinearLayout.LayoutParams(pad * 3, LinearLayout.LayoutParams.WRAP_CONTENT))
                    }
                    list.addView(row)
                }
            }
        }
        fill()
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.customize_touchpad)
            .setView(ScrollView(context).apply { addView(list) })
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
