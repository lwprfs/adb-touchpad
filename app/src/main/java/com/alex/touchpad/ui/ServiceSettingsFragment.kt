package com.alex.touchpad.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.R
import com.alex.touchpad.service.TouchpadAccessibilityService
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** "Service" page: automatic stop, keep-service behaviour, emergency stop and live status. */
class ServiceSettingsFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View = inflater.inflate(R.layout.fragment_settings_service, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val appContainer = appContainer()
        val repo = appContainer.settingsRepository

        bindSwitch(view, R.id.stopScreenOffSwitch, repo.stopOnScreenOffEnabled, onChange = repo::setStopOnScreenOffEnabled)
        bindSwitch(view, R.id.holdPowerSwitch, repo.holdPowerStopEnabled, onChange = repo::setHoldPowerStopEnabled)
        bindSwitch(view, R.id.stopDisconnectSwitch, repo.stopAlsoDisconnects, onChange = repo::setStopAlsoDisconnects)
        bindSwitch(view, R.id.keepServiceSwitch, repo.keepServiceEnabled, onChange = repo::setKeepServiceEnabled)

        view.findViewById<View>(R.id.emergencyStopButton).setOnClickListener {
            TouchpadAccessibilityService.instance?.emergencyStop(reason = "settings_button")
        }

        val accessibilityStatus = view.findViewById<TextView>(R.id.accessibilityStatus)
        val adbStatus = view.findViewById<TextView>(R.id.adbStatus)
        viewLifecycleOwner.lifecycleScope.launch {
            while (isActive) {
                accessibilityStatus.setText(
                    if (TouchpadAccessibilityService.instance != null) {
                        R.string.service_status_accessibility_on
                    } else {
                        R.string.service_status_accessibility_off
                    },
                )
                adbStatus.setText(
                    if (appContainer.sessionManager.isConnected.value) {
                        R.string.service_status_adb_on
                    } else {
                        R.string.service_status_adb_off
                    },
                )
                delay(1000L)
            }
        }
    }
}
