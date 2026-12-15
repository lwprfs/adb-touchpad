package com.alex.touchpad.ui.settings

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

class SettingsSection(
    val title: String,
    val description: String? = null,
    val items: List<SettingItem>,
)

class SettingsCategory(
    val id: String,
    @StringRes val titleRes: Int,
    @StringRes val descriptionRes: Int,
    @DrawableRes val iconRes: Int,
    val sections: List<SettingsSection>,
) {
    val settingCount: Int get() = sections.sumOf { section -> section.items.count { it.countsAsSetting } }
}
