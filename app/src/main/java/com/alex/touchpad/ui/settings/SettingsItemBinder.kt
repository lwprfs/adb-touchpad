package com.alex.touchpad.ui.settings

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import android.text.InputType
import com.alex.touchpad.R
import com.alex.touchpad.service.NavCategory
import com.alex.touchpad.service.NavLayout
import com.alex.touchpad.ui.CalibrationRunner
import com.alex.touchpad.ui.components.StatusBadge
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDivider
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Turns [SettingItem]s into live views. Every control reads from and writes to the existing
 * SettingsRepository StateFlows, so nothing is cached and every change is applied immediately.
 * All collectors hang off [jobParent] so the whole screen can be rebuilt without leaking collectors.
 */
class SettingsItemBinder(
    private val fragment: Fragment,
    private val actionContext: SettingsActionContext,
    private val jobParent: Job,
) {
    private val repo = actionContext.repo
    private val context = fragment.requireContext()
    private val inflater = LayoutInflater.from(context)

    private fun <T> collect(flow: Flow<T>, block: (T) -> Unit) {
        fragment.viewLifecycleOwner.lifecycleScope.launch(jobParent) {
            fragment.viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                flow.collect { block(it) }
            }
        }
    }

    fun addSection(parent: LinearLayout, section: SettingsSection) {
        val root = inflater.inflate(R.layout.view_settings_section, parent, false)
        root.findViewById<TextView>(R.id.sectionTitle).text = section.title
        root.findViewById<TextView>(R.id.sectionDescription).apply {
            text = section.description
            isVisible = !section.description.isNullOrEmpty()
        }
        val items = root.findViewById<LinearLayout>(R.id.sectionItems)
        section.items.forEachIndexed { index, item ->
            if (index > 0) {
                items.addView(
                    MaterialDivider(context).apply { dividerInsetStart = dp(16); dividerInsetEnd = dp(16) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
                )
            }
            items.addView(createItemView(items, item))
        }
        parent.addView(root)
    }

    private fun createItemView(parent: ViewGroup, item: SettingItem): View {
        val view = when (item) {
            is SwitchSetting -> bindSwitch(parent, item)
            is SliderSetting -> bindSlider(parent, item)
            is NumberSetting -> bindNumber(parent, item)
            is DropdownSetting -> bindDropdown(parent, item)
            is ActionSetting -> bindAction(parent, item)
            is InfoSetting -> bindInfo(parent, item)
            is CalibrationSetting -> bindCalibration(parent, item)
            is EdgeZonesSetting -> bindEdgeZones(parent, item)
            is PrefDropdownSetting -> bindPrefDropdown(parent, item)
            is NavLayoutSetting -> bindNavLayout(parent, item)
        }
        bindCommon(view, item)
        return view
    }

    // ---- Shared bits ---------------------------------------------------------------------------

    private fun bindCommon(view: View, item: SettingItem) {
        view.findViewById<TextView>(R.id.settingTitle).text = item.title
        view.findViewById<TextView>(R.id.settingDescription).apply {
            text = item.description
            isVisible = !item.description.isNullOrEmpty()
        }
        val badge = view.findViewById<StatusBadge>(R.id.settingBadge)
        val kind = item.badge
        if (kind != null) {
            badge.setBadge(kind)
            badge.isVisible = true
        }
        val requirement = item.requires ?: return
        val note = view.findViewById<TextView>(R.id.settingNote)
        collect(requirement.flow(repo)) {
            val met = requirement.isMet(repo)
            note.text = requirement.message
            note.isVisible = !met
            val enabled = met || !requirement.blocking
            setEnabledDeep(view, enabled)
            view.alpha = if (enabled) 1f else 0.55f
        }
    }

    private fun setEnabledDeep(view: View, enabled: Boolean) {
        view.isEnabled = enabled
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) setEnabledDeep(view.getChildAt(i), enabled)
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    // ---- Switch ---------------------------------------------------------------------------------

    private fun bindSwitch(parent: ViewGroup, item: SwitchSetting): View {
        val view = inflater.inflate(R.layout.view_setting_switch, parent, false)
        val toggle = view.findViewById<MaterialSwitch>(R.id.settingSwitch)
        toggle.contentDescription = item.title
        val listener = CompoundButton.OnCheckedChangeListener { _, checked -> item.onChange(repo, checked) }
        toggle.setOnCheckedChangeListener(listener)
        collect(item.state(repo)) { value ->
            if (toggle.isChecked != value) {
                toggle.setOnCheckedChangeListener(null)
                toggle.isChecked = value
                toggle.setOnCheckedChangeListener(listener)
            }
        }
        view.setOnClickListener { if (toggle.isEnabled) toggle.toggle() }
        return view
    }

    // ---- Slider ---------------------------------------------------------------------------------

    private fun bindSlider(parent: ViewGroup, item: SliderSetting): View {
        val view = inflater.inflate(R.layout.view_setting_slider, parent, false)
        val slider = view.findViewById<Slider>(R.id.settingSlider)
        val valueText = view.findViewById<TextView>(R.id.settingValue)
        slider.valueFrom = item.min.toFloat()
        slider.valueTo = item.max.toFloat()
        slider.stepSize = 1f
        slider.contentDescription = item.title
        fun label(v: Int) = if (item.unit.isEmpty()) "$v" else if (item.unit == "%") "$v%" else "$v ${item.unit}"
        slider.addOnChangeListener { _, value, fromUser ->
            valueText.text = label(value.toInt())
            if (fromUser) item.onChange(repo, value.toInt())
        }
        collect(item.state(repo)) { value ->
            // A stored value outside the slider's range must not crash the slider; show the nearest valid position.
            val shown = value.coerceIn(item.min, item.max)
            if (slider.value != shown.toFloat()) slider.value = shown.toFloat()
            valueText.text = label(shown)
        }
        return view
    }

    // ---- Number ---------------------------------------------------------------------------------

    private fun bindNumber(parent: ViewGroup, item: NumberSetting): View {
        val view = inflater.inflate(R.layout.view_setting_number, parent, false)
        val layout = view.findViewById<TextInputLayout>(R.id.settingInputLayout)
        val input = view.findViewById<TextInputEditText>(R.id.settingInput)
        val rule = item.rule
        layout.suffixText = rule.unit.takeIf { it.isNotBlank() }
        layout.helperText = SettingsValidation.helperText(context, rule).takeIf { it.isNotBlank() }
        input.inputType = if (rule.integer) {
            InputType.TYPE_CLASS_NUMBER
        } else {
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        }
        input.contentDescription = item.title

        fun show(value: Number) = SettingsValidation.format(value)
        fun commit() {
            when (val result = SettingsValidation.validate(input.text?.toString(), rule)) {
                is NumberResult.Ok -> {
                    layout.error = null
                    item.onCommit(repo, result.value)
                    // Show what the repository actually stored (it may normalise the value).
                    input.setText(show(item.state(repo).value))
                }
                is NumberResult.Invalid -> layout.error = context.getString(result.message, *result.args.toTypedArray())
            }
        }
        collect(item.state(repo)) { value ->
            if (!input.hasFocus()) {
                layout.error = null
                input.setText(show(value))
            }
        }
        input.doAfterTextChanged {
            if (input.hasFocus()) {
                val result = SettingsValidation.validate(it?.toString(), rule)
                layout.error = if (result is NumberResult.Invalid) context.getString(result.message, *result.args.toTypedArray()) else null
            }
        }
        input.setOnFocusChangeListener { _, hasFocus -> if (!hasFocus) commit() }
        input.setOnEditorActionListener { v, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
                v.clearFocus()
                true
            } else {
                false
            }
        }
        return view
    }

    // ---- Dropdown -------------------------------------------------------------------------------

    private fun bindDropdown(parent: ViewGroup, item: DropdownSetting): View {
        val view = inflater.inflate(R.layout.view_setting_dropdown, parent, false)
        val dropdown = view.findViewById<MaterialAutoCompleteTextView>(R.id.settingDropdown)
        dropdown.setAdapter(ArrayAdapter(context, android.R.layout.simple_list_item_1, item.options))
        dropdown.contentDescription = item.title
        dropdown.setOnItemClickListener { _, _, position, _ -> item.onSelect(repo, position) }
        collect(item.changes(repo)) {
            dropdown.setText(item.options.getOrNull(item.current(repo)).orEmpty(), false)
        }
        return view
    }

    // ---- Action ---------------------------------------------------------------------------------

    private fun bindAction(parent: ViewGroup, item: ActionSetting): View {
        val view = inflater.inflate(R.layout.view_setting_action, parent, false)
        val button = view.findViewById<MaterialButton>(R.id.settingButton)
        button.text = item.buttonLabel
        if (item.destructive) {
            button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, R.color.badge_error_bg))
            button.setTextColor(ContextCompat.getColor(context, R.color.badge_error_fg))
        }
        button.setOnClickListener {
            val message = item.confirmMessage
            if (message == null) {
                item.onClick(actionContext)
            } else {
                MaterialAlertDialogBuilder(context)
                    .setTitle(item.title)
                    .setMessage(message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(item.buttonLabel) { _, _ -> item.onClick(actionContext) }
                    .show()
            }
        }
        return view
    }

    // ---- Info -----------------------------------------------------------------------------------

    private fun bindInfo(parent: ViewGroup, item: InfoSetting): View {
        val view = inflater.inflate(R.layout.view_setting_info, parent, false)
        val valueText = view.findViewById<TextView>(R.id.settingValue)
        val provider = item.value
        if (provider == null) {
            valueText.isVisible = false
        } else {
            valueText.text = provider(actionContext)
            val refresh = item.refreshOn
            if (refresh != null) {
                collect(refresh(repo)) { valueText.text = provider(actionContext) }
            }
        }
        return view
    }

    // ---- Calibration ----------------------------------------------------------------------------

    private fun bindCalibration(parent: ViewGroup, item: CalibrationSetting): View {
        val view = inflater.inflate(R.layout.view_setting_calibration, parent, false)
        val valueText = view.findViewById<TextView>(R.id.settingValue)
        val button = view.findViewById<MaterialButton>(R.id.settingButton)
        val note = view.findViewById<TextView>(R.id.settingNote)
        val xFlow = if (item.landscape) repo.cursorCalibrationLandscapeUnitsPerPxX else repo.cursorCalibrationUnitsPerPxX
        val yFlow = if (item.landscape) repo.cursorCalibrationLandscapeUnitsPerPxY else repo.cursorCalibrationUnitsPerPxY
        collect(combine(xFlow, yFlow) { x, y -> x to y }) { (x, y) ->
            valueText.text = if (x > 0f && y > 0f) {
                context.getString(R.string.calibration_values, x, y)
            } else {
                context.getString(R.string.calibration_not_done)
            }
        }
        val isLandscapeNow = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val matches = isLandscapeNow == item.landscape
        button.isEnabled = matches
        if (!matches) {
            note.text = context.getString(if (item.landscape) R.string.calibration_rotate_landscape else R.string.calibration_rotate_portrait)
            note.isVisible = true
        }
        button.setOnClickListener { CalibrationRunner.run(fragment) }
        return view
    }

    // ---- Edge zones editor ----------------------------------------------------------------------

    private fun bindEdgeZones(parent: ViewGroup, item: EdgeZonesSetting): View {
        val view = inflater.inflate(R.layout.view_setting_custom, parent, false)
        val host = view.findViewById<FrameLayout>(R.id.settingCustomHost)
        val editor = EdgeZonesEditorView(context)
        host.addView(editor, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        editor.bind(repo, CoroutineScope(jobParent + Dispatchers.Main.immediate))
        return view
    }

    // ---- Preference dropdown (non-repository values) ---------------------------------------------

    private fun bindPrefDropdown(parent: ViewGroup, item: PrefDropdownSetting): View {
        val view = inflater.inflate(R.layout.view_setting_dropdown, parent, false)
        val dropdown = view.findViewById<MaterialAutoCompleteTextView>(R.id.settingDropdown)
        dropdown.setAdapter(ArrayAdapter(context, android.R.layout.simple_list_item_1, item.options))
        dropdown.contentDescription = item.title
        dropdown.setText(item.options.getOrNull(item.current(context)).orEmpty(), false)
        dropdown.setOnItemClickListener { _, _, position, _ -> item.onSelect(context, position) }
        return view
    }

    // ---- Touchpad button layout -----------------------------------------------------------------

    private fun bindNavLayout(parent: ViewGroup, item: NavLayoutSetting): View {
        val view = inflater.inflate(R.layout.view_setting_custom, parent, false)
        val host = view.findViewById<FrameLayout>(R.id.settingCustomHost)
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        host.addView(list, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))

        fun fill() {
            list.removeAllViews()
            val vanishRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
            }
            val vanishLabel = TextView(context).apply {
                setText(R.string.customize_vanish)
                setTextAppearance(R.style.TextAppearance_Touchpad_BodyStrong)
            }
            val vanishSwitch = MaterialSwitch(context).apply {
                contentDescription = context.getString(R.string.customize_vanish)
                isChecked = NavLayout.vanishEnabled(context)
                setOnCheckedChangeListener { _, checked -> NavLayout.setVanishEnabled(context, checked) }
            }
            vanishRow.addView(vanishLabel, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            vanishRow.addView(vanishSwitch)
            vanishRow.setOnClickListener { vanishSwitch.toggle() }
            list.addView(vanishRow)
            NavCategory.values().forEach { category ->
                list.addView(
                    TextView(context).apply {
                        setText(category.labelRes)
                        setTextAppearance(R.style.TextAppearance_Touchpad_SectionLabel)
                        setPadding(0, dp(12), 0, dp(4))
                    },
                )
                val actions = NavLayout.ordered(context, category)
                actions.forEachIndexed { index, action ->
                    val row = inflater.inflate(R.layout.item_nav_action_row, list, false)
                    val label = context.getString(action.labelRes)
                    row.findViewById<ImageView>(R.id.navIcon).setImageResource(action.iconRes)
                    row.findViewById<TextView>(R.id.navLabel).text = label
                    row.findViewById<MaterialSwitch>(R.id.navSwitch).apply {
                        contentDescription = label
                        isChecked = NavLayout.isShown(context, action)
                        setOnCheckedChangeListener { _, checked -> NavLayout.setShown(context, action, checked) }
                    }
                    fun arrow(id: Int, offset: Int, enabled: Boolean, description: Int) {
                        row.findViewById<ImageButton>(id).apply {
                            isEnabled = enabled
                            alpha = if (enabled) 1f else 0.3f
                            contentDescription = context.getString(description, label)
                            setOnClickListener {
                                NavLayout.move(context, action, offset)
                                fill()
                            }
                        }
                    }
                    arrow(R.id.navUp, -1, index > 0, R.string.customize_move_up)
                    arrow(R.id.navDown, 1, index < actions.lastIndex, R.string.customize_move_down)
                    list.addView(row)
                }
            }
        }
        fill()
        return view
    }
}
