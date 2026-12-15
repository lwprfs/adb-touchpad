package com.alex.touchpad.ui.settings

import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.alex.touchpad.R

class SettingsFragment : Fragment(R.layout.fragment_settings) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (childFragmentManager.findFragmentById(R.id.settingsContainer) == null) {
            childFragmentManager.commit {
                setReorderingAllowed(true)
                replace(R.id.settingsContainer, SettingsOverviewFragment())
            }
        }
    }

    fun openCategory(categoryId: String) {
        if (SettingsCatalog.find(categoryId) == null) return
        val current = childFragmentManager.findFragmentById(R.id.settingsContainer)
        if (current is SettingsCategoryFragment && current.categoryId == categoryId) return
        if (childFragmentManager.backStackEntryCount > 0) {
            childFragmentManager.popBackStackImmediate()
        }
        childFragmentManager.commit {
            setReorderingAllowed(true)
            setCustomAnimations(
                R.anim.settings_enter,
                R.anim.settings_exit,
                R.anim.settings_pop_enter,
                R.anim.settings_pop_exit,
            )
            replace(R.id.settingsContainer, SettingsCategoryFragment.newInstance(categoryId))
            addToBackStack(categoryId)
        }
    }

    fun handleBack(): Boolean {
        if (childFragmentManager.backStackEntryCount > 0) {
            childFragmentManager.popBackStack()
            return true
        }
        return false
    }

    fun popToOverview() {
        if (childFragmentManager.backStackEntryCount > 0) {
            childFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
    }

    val isShowingCategory: Boolean get() = childFragmentManager.backStackEntryCount > 0
}
