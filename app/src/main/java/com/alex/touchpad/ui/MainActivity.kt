package com.alex.touchpad.ui

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.update.AppUpdater
import com.alex.touchpad.update.UpdateActivity
import com.alex.touchpad.update.UpdatePrefs
import kotlinx.coroutines.launch
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import androidx.fragment.app.commitNow
import com.alex.touchpad.R
import com.alex.touchpad.TouchpadApplication
import com.alex.touchpad.ui.home.HomeFragment
import com.alex.touchpad.ui.settings.SettingsFragment
import com.alex.touchpad.ui.setup.SetupFragment
import com.alex.touchpad.ui.status.RuntimeActions
import com.alex.touchpad.ui.status.SystemStatusMonitor
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Thin host for the three primary destinations (Home, Setup, Settings). All three fragments are kept
 * alive (show/hide) so their state survives tab switches, and rotation does not recreate the activity.
 */
class MainActivity : AppCompatActivity(), AppNavigator {

    private lateinit var bottomNav: BottomNavigationView
    private var currentTab = AppTab.HOME
    private var syncingNav = false

    private val container get() = (application as TouchpadApplication).appContainer

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        // Touch the container so the backend / connection loops are running as soon as the UI opens.
        container

        bottomNav = findViewById(R.id.bottomNav)
        if (savedInstanceState == null) {
            // commitNow: applyTab() below must be able to find these fragments to hide them.
            supportFragmentManager.commitNow {
                setReorderingAllowed(true)
                add(R.id.mainContainer, HomeFragment(), TAG_HOME)
                add(R.id.mainContainer, SetupFragment(), TAG_SETUP)
                add(R.id.mainContainer, SettingsFragment(), TAG_SETTINGS)
            }
            currentTab = if (shouldStartOnHome()) AppTab.HOME else AppTab.SETUP
        } else {
            currentTab = savedInstanceState.getString(KEY_TAB)?.let { name ->
                AppTab.values().firstOrNull { it.name == name }
            } ?: AppTab.HOME
        }
        applyTab(currentTab)

        bottomNav.setOnItemSelectedListener { item ->
            if (syncingNav) return@setOnItemSelectedListener true
            val tab = when (item.itemId) {
                R.id.nav_setup -> AppTab.SETUP
                R.id.nav_settings -> AppTab.SETTINGS
                else -> AppTab.HOME
            }
            applyTab(tab)
            true
        }
        bottomNav.setOnItemReselectedListener { item ->
            // Re-tapping Settings returns to the category list.
            if (item.itemId == R.id.nav_settings) {
                settingsFragment()?.popToOverview()
            }
        }

        if (savedInstanceState == null) checkForUpdate()

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() = onBackRequested()
            },
        )
    }

    /** Quiet check on launch when the chosen interval has passed; errors are ignored here. */
    private fun checkForUpdate() {
        val prefs = UpdatePrefs(this)
        if (!prefs.isCheckDue()) return
        lifecycleScope.launch {
            val info = runCatching { AppUpdater.check(prefs.channel) }.getOrNull() ?: return@launch
            prefs.lastCheck = System.currentTimeMillis()
            if (!info.isNewer || isFinishing || isDestroyed) return@launch
            MaterialAlertDialogBuilder(this@MainActivity)
                .setTitle(R.string.update_title)
                .setMessage(getString(R.string.update_available, info.versionName))
                .setPositiveButton(R.string.update_view) { _, _ ->
                    startActivity(Intent(this@MainActivity, UpdateActivity::class.java))
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_TAB, currentTab.name)
    }

    /** Start on Home when setup was completed before, or when the live device state already satisfies it. */
    private fun shouldStartOnHome(): Boolean {
        if (UiPreferences(this).setupCompleted) return true
        return runCatching { SystemStatusMonitor(this, container).read().setupComplete }.getOrDefault(false)
    }

    // ---- AppNavigator ---------------------------------------------------------------------------

    override fun showTab(tab: AppTab) {
        applyTab(tab)
    }

    override fun openSettingsCategory(categoryId: String) {
        applyTab(AppTab.SETTINGS)
        supportFragmentManager.executePendingTransactions()
        settingsFragment()?.openCategory(categoryId)
    }

    private fun applyTab(tab: AppTab) {
        currentTab = tab
        supportFragmentManager.commit {
            setReorderingAllowed(true)
            toggle(this, supportFragmentManager.findFragmentByTag(TAG_HOME), tab == AppTab.HOME)
            toggle(this, supportFragmentManager.findFragmentByTag(TAG_SETUP), tab == AppTab.SETUP)
            toggle(this, supportFragmentManager.findFragmentByTag(TAG_SETTINGS), tab == AppTab.SETTINGS)
        }
        val itemId = when (tab) {
            AppTab.HOME -> R.id.nav_home
            AppTab.SETUP -> R.id.nav_setup
            AppTab.SETTINGS -> R.id.nav_settings
        }
        if (bottomNav.selectedItemId != itemId) {
            syncingNav = true
            bottomNav.selectedItemId = itemId
            syncingNav = false
        }
    }

    private fun toggle(transaction: androidx.fragment.app.FragmentTransaction, fragment: Fragment?, visible: Boolean) {
        if (fragment == null) return
        if (visible) transaction.show(fragment) else transaction.hide(fragment)
    }

    private fun settingsFragment(): SettingsFragment? =
        supportFragmentManager.findFragmentByTag(TAG_SETTINGS) as? SettingsFragment

    // ---- Back handling --------------------------------------------------------------------------

    private fun onBackRequested() {
        // 1) Close an open settings category first.
        if (currentTab == AppTab.SETTINGS && settingsFragment()?.handleBack() == true) return
        // 2) Any other tab goes back to Home.
        if (currentTab != AppTab.HOME) {
            applyTab(AppTab.HOME)
            return
        }
        // 3) Leaving while touch capture is running needs an explicit decision.
        if (container.overlayDesired.value || container.overlayAttached.value) {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.leave_active_title)
                .setMessage(R.string.leave_active_message)
                .setPositiveButton(R.string.leave_active_stop) { _, _ ->
                    RuntimeActions(container).stopCapture()
                    finish()
                }
                .setNeutralButton(R.string.leave_active_keep) { _, _ -> finish() }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
            return
        }
        finish()
    }

    private companion object {
        const val TAG_HOME = "tab_home"
        const val TAG_SETUP = "tab_setup"
        const val TAG_SETTINGS = "tab_settings"
        const val KEY_TAB = "current_tab"
    }
}
