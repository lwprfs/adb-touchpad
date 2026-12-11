package com.alex.touchpad.ui.settings

import android.content.Context
import androidx.fragment.app.Fragment
import com.alex.touchpad.core.AppContainer
import com.alex.touchpad.settings.SettingsRepository
import com.alex.touchpad.ui.components.BadgeKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * A dependency between settings. [blocking] requirements disable the control while unmet;
 * non-blocking ones only show an explanation (used for mode-specific settings).
 */
class Requirement(
    val flow: (SettingsRepository) -> StateFlow<Boolean>,
    val message: String,
    val blocking: Boolean = true,
    val invert: Boolean = false,
) {
    fun isMet(repo: SettingsRepository): Boolean = flow(repo).value != invert
}

/** Services an item action can use. Implemented by the category fragment. */
interface ConfigIo {
    fun exportConfig()
    fun importConfig()
}

class SettingsActionContext(
    val fragment: Fragment,
    val container: AppContainer,
    val configIo: ConfigIo,
) {
    val repo: SettingsRepository get() = container.settingsRepository
}

sealed class SettingItem {
    abstract val title: String
    open val description: String? = null
    open val requires: Requirement? = null
    open val badge: BadgeKind? = null

    /** False for pure information/action rows that are not a stored setting. */
    open val countsAsSetting: Boolean get() = true
}

class SwitchSetting(
    override val title: String,
    override val description: String?,
    val state: (SettingsRepository) -> StateFlow<Boolean>,
    val onChange: (SettingsRepository, Boolean) -> Unit,
    override val requires: Requirement? = null,
    override val badge: BadgeKind? = null,
) : SettingItem()

/** Integer slider; [min]/[max] are the real limits enforced by the repository or backend. */
class SliderSetting(
    override val title: String,
    override val description: String?,
    val state: (SettingsRepository) -> StateFlow<Int>,
    val min: Int,
    val max: Int,
    val unit: String,
    val onChange: (SettingsRepository, Int) -> Unit,
    override val requires: Requirement? = null,
    override val badge: BadgeKind? = null,
) : SettingItem()

class NumberSetting(
    override val title: String,
    override val description: String?,
    val state: (SettingsRepository) -> StateFlow<Number>,
    val rule: NumberRule,
    val onCommit: (SettingsRepository, Double) -> Unit,
    override val requires: Requirement? = null,
    override val badge: BadgeKind? = null,
) : SettingItem()

class DropdownSetting(
    override val title: String,
    override val description: String?,
    val options: List<String>,
    val current: (SettingsRepository) -> Int,
    val changes: (SettingsRepository) -> Flow<Any?>,
    val onSelect: (SettingsRepository, Int) -> Unit,
    override val requires: Requirement? = null,
    override val badge: BadgeKind? = null,
) : SettingItem()

class ActionSetting(
    override val title: String,
    override val description: String?,
    val buttonLabel: String,
    val destructive: Boolean = false,
    /** When set, a confirmation dialog with this message is shown before [onClick] runs. */
    val confirmMessage: String? = null,
    override val requires: Requirement? = null,
    override val badge: BadgeKind? = null,
    val onClick: (SettingsActionContext) -> Unit,
) : SettingItem() {
    override val countsAsSetting: Boolean get() = false
}

class InfoSetting(
    override val title: String,
    override val description: String? = null,
    /** Optional live value (e.g. app version). */
    val value: ((SettingsActionContext) -> String)? = null,
    /** When set, [value] is recomputed whenever this flow emits. */
    val refreshOn: ((SettingsRepository) -> Flow<Any?>)? = null,
) : SettingItem() {
    override val countsAsSetting: Boolean get() = false
}

/** Shows the learned cursor mapping for one orientation and lets the user run calibration. */
class CalibrationSetting(val landscape: Boolean) : SettingItem() {
    override val title: String = if (landscape) "Landscape calibration" else "Portrait calibration"
    override val description: String =
        if (landscape) {
            "Rotate the phone to landscape, then calibrate. Used for cursor accuracy in landscape."
        } else {
            "Keep the phone in portrait, then calibrate. Used for cursor accuracy in portrait."
        }
}

/** Portrait/landscape edge-strip editor for fullscreen mode (wraps the existing SideZoneEditorView). */
class EdgeZonesSetting(override val requires: Requirement? = null) : SettingItem() {
    override val title: String = "Edge strip sizes"
    override val description: String =
        "Drag the edges to choose how much of each screen side keeps normal touch in Fullscreen Mouse mode."
}

/** Dropdown for values that live outside SettingsRepository (e.g. update preferences). */
class PrefDropdownSetting(
    override val title: String,
    override val description: String?,
    val options: List<String>,
    val current: (Context) -> Int,
    val onSelect: (Context, Int) -> Unit,
) : SettingItem()

/** Inline editor for the floating touchpad's button bar: visibility and order of every button. */
class NavLayoutSetting(override val requires: Requirement? = null) : SettingItem() {
    override val title: String = "Button layout"
    override val description: String =
        "Choose which buttons appear under the floating pad and reorder them with the arrows."
    override val countsAsSetting: Boolean get() = true
}
