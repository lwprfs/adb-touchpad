package com.alex.touchpad.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Spinner
import androidx.fragment.app.Fragment
import com.alex.touchpad.R
import com.alex.touchpad.settings.SwipeAction

/** "Gestures" page: enable/disable individual trackpad gestures, timings and three-finger swipe actions. */
class GestureSettingsFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings_gestures, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = appContainer().settingsRepository

        bindSwitch(view, R.id.tapClickSwitch, repo.tapToClickEnabled, onChange = repo::setTapToClickEnabled)
        bindSwitch(view, R.id.tapDragSwitch, repo.tapToDragEnabled, onChange = repo::setTapToDragEnabled)
        bindSwitch(view, R.id.twoTapSwitch, repo.twoFingerTapEnabled, onChange = repo::setTwoFingerTapEnabled)
        bindSwitch(view, R.id.twoLongSwitch, repo.twoFingerLongPressEnabled, onChange = repo::setTwoFingerLongPressEnabled)
        bindSwitch(view, R.id.twoScrollSwitch, repo.twoFingerScrollEnabled, onChange = repo::setTwoFingerScrollEnabled)
        bindSwitch(view, R.id.threeTapSwitch, repo.threeFingerTapEnabled, onChange = repo::setThreeFingerTapEnabled)
        bindSwitch(view, R.id.threeSwipeSwitch, repo.threeFingerSwipeEnabled, onChange = repo::setThreeFingerSwipeEnabled)

        bindSeekBar(
            view, R.id.tapTimeoutSeek, R.id.tapTimeoutLabel, repo.tapTimeoutMs, 100, 1500,
            { getString(R.string.gesture_tap_timeout_label, it) },
            repo::setTapTimeoutMs,
        )
        bindSeekBar(
            view, R.id.doubleTapSeek, R.id.doubleTapLabel, repo.doubleTapIntervalMs, 100, 1000,
            { getString(R.string.gesture_double_tap_label, it) },
            repo::setDoubleTapIntervalMs,
        )

        bindSwipeSpinner(view, R.id.swipeUpSpinner, repo.swipeUpAction.value, repo::setSwipeUpAction)
        bindSwipeSpinner(view, R.id.swipeDownSpinner, repo.swipeDownAction.value, repo::setSwipeDownAction)
        bindSwipeSpinner(view, R.id.swipeLeftSpinner, repo.swipeLeftAction.value, repo::setSwipeLeftAction)
        bindSwipeSpinner(view, R.id.swipeRightSpinner, repo.swipeRightAction.value, repo::setSwipeRightAction)
    }

    private fun bindSwipeSpinner(root: View, id: Int, current: SwipeAction, onChange: (SwipeAction) -> Unit) {
        val spinner = root.findViewById<Spinner>(id)
        val actions = SwipeAction.values()
        val labels = actions.map { action ->
            getString(
                when (action) {
                    SwipeAction.NONE -> R.string.swipe_action_none
                    SwipeAction.HOME -> R.string.swipe_action_home
                    SwipeAction.BACK -> R.string.swipe_action_back
                    SwipeAction.RECENTS -> R.string.swipe_action_recents
                    SwipeAction.NOTIFICATIONS -> R.string.swipe_action_notifications
                },
            )
        }
        spinner.adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_dropdown_item, labels)
        spinner.setSelection(current.ordinal, false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, position: Int, itemId: Long) {
                onChange(actions[position])
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }
    }
}
