package com.alex.touchpad.ui.settings

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import com.alex.touchpad.R
import com.alex.touchpad.settings.EdgeZones
import com.alex.touchpad.settings.SettingsRepository
import com.alex.touchpad.ui.SideZoneEditorView
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.slider.Slider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Fullscreen edge-strip editor (port of the old Fullscreen page logic). Strips are edited as a pending
 * copy per orientation and written on Apply, or immediately when "apply while dragging" is on.
 */
class EdgeZonesEditorView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : LinearLayout(context, attrs, defStyleAttr) {

    private val editor: SideZoneEditorView
    private val areaLabel: TextView
    private val dirtyLabel: TextView
    private val otherSides: View
    private val sliders: Map<String, Slider>
    private val labels: Map<String, TextView>
    private lateinit var repo: SettingsRepository

    private var pendingPortrait = EdgeZones()
    private var pendingLandscape = EdgeZones()
    private var editingLandscape = false
    private var updatingFromCode = false

    init {
        orientation = VERTICAL
        LayoutInflater.from(context).inflate(R.layout.view_edge_zones_editor, this, true)
        editor = findViewById(R.id.zoneEditor)
        areaLabel = findViewById(R.id.zoneArea)
        dirtyLabel = findViewById(R.id.zoneDirty)
        otherSides = findViewById(R.id.zoneOtherSides)
        sliders = mapOf(
            "left" to findViewById<Slider>(R.id.zoneLeftSlider),
            "top" to findViewById<Slider>(R.id.zoneTopSlider),
            "right" to findViewById<Slider>(R.id.zoneRightSlider),
            "bottom" to findViewById<Slider>(R.id.zoneBottomSlider),
        )
        labels = mapOf(
            "left" to findViewById<TextView>(R.id.zoneLeftLabel),
            "top" to findViewById<TextView>(R.id.zoneTopLabel),
            "right" to findViewById<TextView>(R.id.zoneRightLabel),
            "bottom" to findViewById<TextView>(R.id.zoneBottomLabel),
        )
    }

    fun bind(repository: SettingsRepository, scope: CoroutineScope) {
        repo = repository
        pendingPortrait = repo.keepZonesPortrait.value
        pendingLandscape = repo.keepZonesLandscape.value

        sliders.forEach { (side, slider) ->
            slider.valueTo = SettingsRepository.KEEP_ZONE_MAX_PERCENT.toFloat()
            slider.addOnChangeListener { _, value, fromUser ->
                if (!updatingFromCode && fromUser) onSideChanged(side, value.toInt())
            }
        }
        findViewById<MaterialButtonToggleGroup>(R.id.zoneOrientationGroup).apply {
            check(R.id.zoneOrientPortrait)
            addOnButtonCheckedListener { _, checkedId, isChecked ->
                if (isChecked) {
                    editingLandscape = checkedId == R.id.zoneOrientLandscape
                    refreshUi()
                }
            }
        }
        findViewById<View>(R.id.zoneApplyButton).setOnClickListener { applyPending() }
        findViewById<View>(R.id.zoneCancelButton).setOnClickListener {
            pendingPortrait = repo.keepZonesPortrait.value
            pendingLandscape = repo.keepZonesLandscape.value
            refreshUi()
        }
        findViewById<View>(R.id.zoneResetButton).setOnClickListener {
            setPending(EdgeZones())
            refreshUi()
        }

        // Linking changes how many sliders are visible and snaps all sides to the left value.
        repo.keepEdgesLinked.onEach { linked ->
            if (linked) {
                val v = currentPending().left
                if (currentPending() != EdgeZones(v, v, v, v)) setPending(EdgeZones(v, v, v, v))
            }
            refreshUi()
        }.launchIn(scope)
        // Zones changed elsewhere (reset all, import, other screen): follow them if there is nothing unsaved.
        repo.keepZonesPortrait.onEach { pendingPortrait = it; refreshUi() }.launchIn(scope)
        repo.keepZonesLandscape.onEach { pendingLandscape = it; refreshUi() }.launchIn(scope)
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

    private fun refreshUi() {
        val zones = currentPending()
        val linked = repo.keepEdgesLinked.value
        otherSides.visibility = if (linked) GONE else VISIBLE
        updatingFromCode = true
        sliders["left"]?.value = zones.left.toFloat()
        sliders["top"]?.value = zones.top.toFloat()
        sliders["right"]?.value = zones.right.toFloat()
        sliders["bottom"]?.value = zones.bottom.toFloat()
        updatingFromCode = false
        labels["top"]?.text = context.getString(R.string.keep_edge_top, zones.top)
        labels["bottom"]?.text = context.getString(R.string.keep_edge_bottom, zones.bottom)
        labels["right"]?.text = context.getString(R.string.keep_edge_right, zones.right)
        labels["left"]?.text = if (linked) {
            context.getString(R.string.keep_edge_all, zones.left)
        } else {
            context.getString(R.string.keep_edge_left, zones.left)
        }
        editor.setPreview(editingLandscape, zones)
        areaLabel.text = context.getString(R.string.keep_edges_area_label, editor.mouseAreaPercent())
        val dirty = pendingPortrait != repo.keepZonesPortrait.value || pendingLandscape != repo.keepZonesLandscape.value
        dirtyLabel.setText(if (dirty) R.string.keep_edges_dirty else R.string.keep_edges_saved)
    }
}
