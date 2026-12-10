package com.alex.touchpad.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.alex.touchpad.R

/** "Navigation" page: which categories the bar under the floating touchpad shows. */
class NavigationSettingsFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings_navigation, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val repo = appContainer().settingsRepository
        bindSwitch(view, R.id.navBarSwitch, repo.navBarEnabled, onChange = repo::setNavBarEnabled)
        bindSwitch(view, R.id.navCatNavSwitch, repo.navCategoryNavigationEnabled, onChange = repo::setNavCategoryNavigationEnabled)
        bindSwitch(view, R.id.navCatMediaSwitch, repo.navCategoryMediaEnabled, onChange = repo::setNavCategoryMediaEnabled)
        bindSwitch(view, R.id.navCatSystemSwitch, repo.navCategorySystemEnabled, onChange = repo::setNavCategorySystemEnabled)
    }
}
