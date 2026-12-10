package com.alex.touchpad.ui

import android.view.View
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.TouchpadApplication
import com.alex.touchpad.core.AppContainer
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal fun Fragment.appContainer(): AppContainer =
    (requireActivity().application as TouchpadApplication).appContainer

/** Two-way binding between a switch and a boolean setting; applies immediately and follows external changes. */
internal fun Fragment.bindSwitch(
    root: View,
    id: Int,
    flow: StateFlow<Boolean>,
    invert: Boolean = false,
    onChange: (Boolean) -> Unit,
): SwitchCompat {
    val sw = root.findViewById<SwitchCompat>(id)
    sw.isChecked = flow.value != invert
    sw.setOnCheckedChangeListener { _, checked -> onChange(checked != invert) }
    viewLifecycleOwner.lifecycleScope.launch {
        flow.collect { value ->
            val target = value != invert
            if (sw.isChecked != target) {
                sw.isChecked = target
            }
        }
    }
    return sw
}

/** Two-way binding between a SeekBar (min..max) and an Int setting, with a formatted label. */
internal fun Fragment.bindSeekBar(
    root: View,
    seekId: Int,
    labelId: Int,
    flow: StateFlow<Int>,
    min: Int,
    max: Int,
    format: (Int) -> String,
    onChange: (Int) -> Unit,
) {
    val seek = root.findViewById<SeekBar>(seekId)
    val label = root.findViewById<TextView>(labelId)
    seek.max = max - min
    seek.progress = (flow.value - min).coerceIn(0, max - min)
    label.text = format(flow.value)
    seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
            val value = progress + min
            label.text = format(value)
            if (fromUser) {
                onChange(value)
            }
        }

        override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

        override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
    })
    viewLifecycleOwner.lifecycleScope.launch {
        flow.collect { value ->
            val target = (value - min).coerceIn(0, max - min)
            if (seek.progress != target) {
                seek.progress = target
            }
            label.text = format(value)
        }
    }
}
