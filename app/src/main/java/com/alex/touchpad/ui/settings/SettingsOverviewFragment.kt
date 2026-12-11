package com.alex.touchpad.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.alex.touchpad.R
import com.alex.touchpad.update.UpdateActivity

/** Settings landing page: touchpad customisation plus one card per category. */
class SettingsOverviewFragment : Fragment(R.layout.fragment_settings_overview) {

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        view.findViewById<View>(R.id.customizeTouchpadButton).setOnClickListener {
            TouchpadCustomizeDialog.show(requireContext())
        }
        view.findViewById<View>(R.id.appUpdatesButton).setOnClickListener {
            startActivity(Intent(requireContext(), UpdateActivity::class.java))
        }
        val list = view.findViewById<RecyclerView>(R.id.settingsCategoryList)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = SettingsCategoryAdapter(SettingsCatalog.categories) { category ->
            (parentFragment as? SettingsFragment)?.openCategory(category.id)
        }
    }
}
