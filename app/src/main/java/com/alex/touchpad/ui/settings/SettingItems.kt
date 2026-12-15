package com.alex.touchpad.ui.settings

import android.content.Context
import androidx.fragment.app.Fragment
import com.alex.touchpad.core.AppContainer
import com.alex.touchpad.settings.SettingsRepository
import com.alex.touchpad.ui.components.BadgeKind
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

class Requirement(
    val flow: (SettingsRepository) -> StateFlow<Boolean>,
    val message: String,
    val blocking: Boolean = true,
    val invert: Boolean = false,
) {
    fun isMet(repo: SettingsRepository): Boolean = flow(repo).value != invert
}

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
    val value: ((SettingsActionContext) -> String)? = null,
    val refreshOn: ((SettingsRepository) -> Flow<Any?>)? = null,
) : SettingItem() {
    override val countsAsSetting: Boolean get() = false
}

class CalibrationSetting(val landscape: Boolean) : SettingItem() {
    override val title: String = if (landscape) "Landscape calibration" else "Portrait calibration"
    override val description: String =
        if (landscape) {
            "Rotate the phone to landscape, then calibrate. Used for cursor accuracy in landscape."
        } else {
            "Keep the phone in portrait, then calibrate. Used for cursor accuracy in portrait."
        }
}

class EdgeZonesSetting(override val requires: Requirement? = null) : SettingItem() {
    override val title: String = "Edge strip sizes"
    override val description: String =
        "Drag the edges to choose how much of each screen side keeps normal touch in Fullscreen Mouse mode."
}

class PrefDropdownSetting(
    override val title: String,
    override val description: String?,
    val options: List<String>,
    val current: (Context) -> Int,
    val onSelect: (Context, Int) -> Unit,
) : SettingItem()

class NavLayoutSetting(override val requires: Requirement? = null) : SettingItem() {
    override val title: String = "Button layout"
    override val description: String =
        "Choose which buttons appear under the floating pad and reorder them with the arrows."
    override val countsAsSetting: Boolean get() = true
}
