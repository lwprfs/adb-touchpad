package com.alex.touchpad.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.alex.touchpad.R
import com.alex.touchpad.settings.SettingsRepository

/** "Touchpad" page: floating window size, opacity, position and the mouse-wheel strip. All changes apply live. */
class TouchpadLayoutSettingsFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings_touchpad_layout, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = appContainer().settingsRepository

        bindSwitch(view, R.id.floatingSwitch, repo.touchpadWindowModeEnabled, onChange = repo::setTouchpadWindowModeEnabled)
        bindSwitch(view, R.id.proportionalSwitch, repo.windowProportional, onChange = repo::setWindowProportional)
        bindSwitch(view, R.id.stripInvertSwitch, repo.scrollStripInverted, onChange = repo::setScrollStripInverted)

        bindSeekBar(
            view, R.id.widthSeek, R.id.widthLabel, repo.windowWidthPercent,
            SettingsRepository.WINDOW_SIZE_MIN, 100,
            { getString(R.string.touchpad_width_label, it) },
        ) { width ->
            repo.setWindowWidthPercent(width)
            if (repo.windowProportional.value) {
                repo.setWindowHeightPercent(width)
            }
        }
        bindSeekBar(
            view, R.id.heightSeek, R.id.heightLabel, repo.windowHeightPercent,
            SettingsRepository.WINDOW_HEIGHT_MIN, SettingsRepository.WINDOW_HEIGHT_MAX,
            { getString(R.string.touchpad_height_label, it) },
        ) { height ->
            repo.setWindowHeightPercent(height)
            if (repo.windowProportional.value) {
                repo.setWindowWidthPercent(height)
            }
        }
        bindSeekBar(
            view, R.id.opacitySeek, R.id.opacityLabel, repo.windowOpacityPercent,
            SettingsRepository.WINDOW_OPACITY_MIN, 100,
            { getString(R.string.touchpad_opacity_label, it) },
            repo::setWindowOpacityPercent,
        )
        bindSeekBar(
            view, R.id.stripSensSeek, R.id.stripSensLabel, repo.scrollStripSensitivityPercent,
            50, 300,
            { getString(R.string.touchpad_strip_sensitivity_label, it) },
            repo::setScrollStripSensitivityPercent,
        )

        view.findViewById<View>(R.id.resetSizeButton).setOnClickListener { repo.resetWindowSize() }
        view.findViewById<View>(R.id.resetPositionButton).setOnClickListener { repo.setWindowPosition(-1, -1) }
    }
}
