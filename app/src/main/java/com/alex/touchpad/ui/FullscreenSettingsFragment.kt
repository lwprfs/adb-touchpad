package com.alex.touchpad.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.alex.touchpad.R
import com.alex.touchpad.settings.EdgeZones
import com.alex.touchpad.settings.SettingsRepository

/**
 * "Fullscreen" page. Edge strips are edited as a pending copy per orientation and only written to the
 * settings on Apply (or immediately when "apply live" is on). The amber preview exists only in this view.
 */
class FullscreenSettingsFragment : Fragment() {

    private lateinit var repo: SettingsRepository
    private lateinit var editor: SideZoneEditorView
    private lateinit var areaLabel: TextView
    private lateinit var dirtyLabel: TextView
    private lateinit var seeks: Map<String, SeekBar>
    private lateinit var labels: Map<String, TextView>
    private lateinit var seekRows: List<View>

    private var pendingPortrait = EdgeZones()
    private var pendingLandscape = EdgeZones()
    private var editingLandscape = false
    private var updatingFromCode = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings_fullscreen, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        repo = appContainer().settingsRepository
        editor = view.findViewById<SideZoneEditorView>(R.id.zoneEditor)
        areaLabel = view.findViewById<TextView>(R.id.zoneArea)
        dirtyLabel = view.findViewById<TextView>(R.id.dirtyLabel)

        // "Enable Fullscreen Mouse Mode" is the inverse of the floating-window mode flag.
        bindSwitch(view, R.id.fullscreenSwitch, repo.touchpadWindowModeEnabled, invert = true, onChange = repo::setTouchpadWindowModeEnabled)
        bindSwitch(view, R.id.keepEdgesSwitch, repo.keepEdgesEnabled, onChange = repo::setKeepEdgesEnabled)
        bindSwitch(view, R.id.landscapeEnabledSwitch, repo.keepEdgesLandscapeEnabled, onChange = repo::setKeepEdgesLandscapeEnabled)
        bindSwitch(view, R.id.liveApplySwitch, repo.keepEdgesLiveApply, onChange = repo::setKeepEdgesLiveApply)
        bindSwitch(view, R.id.linkedSwitch, repo.keepEdgesLinked) { linked ->
            repo.setKeepEdgesLinked(linked)
            if (linked) {
                val v = currentPending().left
                setPending(EdgeZones(v, v, v, v))
            }
            refreshSeekVisibility()
            refreshUi()
        }

        seeks = mapOf(
            "top" to view.findViewById<SeekBar>(R.id.topSeek),
            "bottom" to view.findViewById<SeekBar>(R.id.bottomSeek),
            "left" to view.findViewById<SeekBar>(R.id.leftSeek),
            "right" to view.findViewById<SeekBar>(R.id.rightSeek),
        )
        labels = mapOf(
            "top" to view.findViewById<TextView>(R.id.topLabel),
            "bottom" to view.findViewById<TextView>(R.id.bottomLabel),
            "left" to view.findViewById<TextView>(R.id.leftLabel),
            "right" to view.findViewById<TextView>(R.id.rightLabel),
        )
        seekRows = listOf(
            view.findViewById<View>(R.id.topSeek), view.findViewById<View>(R.id.topLabel),
            view.findViewById<View>(R.id.bottomSeek), view.findViewById<View>(R.id.bottomLabel),
            view.findViewById<View>(R.id.rightSeek), view.findViewById<View>(R.id.rightLabel),
        )
        seeks.forEach { (side, seek) ->
            seek.max = SettingsRepository.KEEP_ZONE_MAX_PERCENT
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (updatingFromCode || !fromUser) return
                    onSideChanged(side, progress)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
            })
        }

        pendingPortrait = repo.keepZonesPortrait.value
        pendingLandscape = repo.keepZonesLandscape.value
        view.findViewById<RadioGroup>(R.id.orientationGroup).setOnCheckedChangeListener { _, checkedId ->
            editingLandscape = checkedId == R.id.orientLandscape
            refreshUi()
        }

        view.findViewById<View>(R.id.applyButton).setOnClickListener { applyPending() }
        view.findViewById<View>(R.id.cancelButton).setOnClickListener {
            pendingPortrait = repo.keepZonesPortrait.value
            pendingLandscape = repo.keepZonesLandscape.value
            refreshUi()
        }
        view.findViewById<View>(R.id.resetButton).setOnClickListener {
            setPending(EdgeZones())
            refreshUi()
        }
        refreshSeekVisibility()
        refreshUi()
    }

    private fun currentPending(): EdgeZones = if (editingLandscape) pendingLandscape else pendingPortrait

    private fun setPending(zones: EdgeZones) {
        if (editingLandscape) pendingLandscape = zones else pendingPortrait = zones
        if (repo.keepEdgesLiveApply.value) {
            repo.setKeepZones(editingLandscape, zones)
        }
    }

    private fun onSideChanged(side: String, value: Int) {
        val z = currentPending()
        val updated = if (repo.keepEdgesLinked.value) {
            EdgeZones(value, value, value, value)
        } else {
            when (side) {
                "top" -> z.copy(top = value)
                "bottom" -> z.copy(bottom = value)
                "left" -> z.copy(left = value)
                else -> z.copy(right = value)
            }
        }
        setPending(updated)
        refreshUi()
    }

    private fun applyPending() {
        repo.setKeepZones(false, pendingPortrait)
        repo.setKeepZones(true, pendingLandscape)
        refreshUi()
    }

    /** In "same size for all sides" mode only one slider (the left one) is shown and it drives every edge. */
    private fun refreshSeekVisibility() {
        val visibility = if (repo.keepEdgesLinked.value) View.GONE else View.VISIBLE
        seekRows.forEach { it.visibility = visibility }
    }

    private fun refreshUi() {
        val zones = currentPending()
        updatingFromCode = true
        seeks["top"]?.progress = zones.top
        seeks["bottom"]?.progress = zones.bottom
        seeks["left"]?.progress = zones.left
        seeks["right"]?.progress = zones.right
        updatingFromCode = false
        val linked = repo.keepEdgesLinked.value
        labels["top"]?.text = getString(R.string.keep_edge_top, zones.top)
        labels["bottom"]?.text = getString(R.string.keep_edge_bottom, zones.bottom)
        labels["right"]?.text = getString(R.string.keep_edge_right, zones.right)
        labels["left"]?.text = if (linked) {
            getString(R.string.keep_edge_all, zones.left)
        } else {
            getString(R.string.keep_edge_left, zones.left)
        }
        editor.setPreview(editingLandscape, zones)
        areaLabel.text = getString(R.string.keep_edges_area_label, editor.mouseAreaPercent())
        val dirty = pendingPortrait != repo.keepZonesPortrait.value || pendingLandscape != repo.keepZonesLandscape.value
        dirtyLabel.setText(if (dirty) R.string.keep_edges_dirty else R.string.keep_edges_saved)
    }
}
