package com.alex.touchpad.ui.settings

import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.alex.touchpad.R
import com.alex.touchpad.backend.ShizukuShell
import rikka.shizuku.Shizuku

/** Settings landing page: one card per category. */
class SettingsOverviewFragment : Fragment(R.layout.fragment_settings_overview) {

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { requestCode, result ->
        if (requestCode == SHIZUKU_REQUEST) {
            toast(
                if (result == PackageManager.PERMISSION_GRANTED) R.string.shizuku_granted
                else R.string.shizuku_denied,
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun toast(message: Int) {
        context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() }
    }

    private fun requestShizuku() {
        when {
            !ShizukuShell.isRunning() -> toast(R.string.shizuku_not_running)
            !ShizukuShell.isReady() -> runCatching { Shizuku.requestPermission(SHIZUKU_REQUEST) }
        }
    }

    private companion object {
        const val SHIZUKU_REQUEST = 4201
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val shizukuSwitch = view.findViewById<SwitchCompat>(R.id.shizukuSwitch)
        shizukuSwitch.isChecked = ShizukuShell.isEnabled(requireContext())
        shizukuSwitch.setOnCheckedChangeListener { _, checked ->
            ShizukuShell.setEnabled(requireContext(), checked)
            if (checked) requestShizuku()
        }
        val list = view.findViewById<RecyclerView>(R.id.settingsCategoryList)
        list.layoutManager = LinearLayoutManager(requireContext())
        list.adapter = SettingsCategoryAdapter(SettingsCatalog.categories) { category ->
            (parentFragment as? SettingsFragment)?.openCategory(category.id)
        }
    }
}
