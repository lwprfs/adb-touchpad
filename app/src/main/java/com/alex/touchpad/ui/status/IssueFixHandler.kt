package com.alex.touchpad.ui.status

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.R
import com.alex.touchpad.ui.AppTab
import com.alex.touchpad.ui.appContainer
import com.alex.touchpad.ui.navigator
import kotlinx.coroutines.launch

/**
 * Executes an [IssueFix] on behalf of a fragment. Construct it as a property of the fragment so the
 * notification-permission launcher is registered before the fragment starts.
 */
class IssueFixHandler(
    private val fragment: Fragment,
    private val onNavigatedAway: () -> Unit = {},
) {
    private val notificationLauncher = fragment.registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    fun perform(fix: IssueFix) {
        val context = fragment.context ?: return
        when (fix) {
            IssueFix.OPEN_ABOUT_PHONE -> launchSettings(Intent(Settings.ACTION_DEVICE_INFO_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            IssueFix.OPEN_DEVELOPER_OPTIONS -> launchSettings(
                Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                Intent(Settings.ACTION_DEVICE_INFO_SETTINGS),
                Intent(Settings.ACTION_SETTINGS),
            )
            IssueFix.OPEN_ACCESSIBILITY -> launchSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Intent(Settings.ACTION_SETTINGS))
            IssueFix.OPEN_APP_INFO -> launchSettings(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)),
                Intent(Settings.ACTION_SETTINGS),
            )
            IssueFix.GO_TO_PAIRING -> {
                fragment.navigator()?.showTab(AppTab.SETUP)
                onNavigatedAway()
            }
            IssueFix.CONNECT_BACKEND -> fragment.viewLifecycleOwnerLiveScopeLaunch {
                val ok = RuntimeActions(fragment.appContainer()).connectBackend()
                toast(if (ok) R.string.fix_connect_success else R.string.fix_connect_failed)
            }
            IssueFix.RECONNECT_BACKEND -> fragment.viewLifecycleOwnerLiveScopeLaunch {
                val ok = RuntimeActions(fragment.appContainer()).reconnectBackend()
                toast(if (ok) R.string.fix_connect_success else R.string.fix_connect_failed)
            }
            IssueFix.LAUNCH_DAEMON -> fragment.viewLifecycleOwnerLiveScopeLaunch {
                val message = fragment.appContainer().launchExperimentalShellDaemon()
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
            IssueFix.REQUEST_NOTIFICATIONS -> notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun launchSettings(vararg candidates: Intent) {
        val context = fragment.context ?: return
        for (intent in candidates) {
            try {
                fragment.startActivity(intent)
                return
            } catch (_: ActivityNotFoundException) {
                // Try the next, more generic, settings screen.
            } catch (_: SecurityException) {
                // Same: some OEM builds refuse specific screens.
            }
        }
        Toast.makeText(context, R.string.fix_settings_unavailable, Toast.LENGTH_LONG).show()
    }

    private fun toast(res: Int) {
        val context = fragment.context ?: return
        Toast.makeText(context, res, Toast.LENGTH_SHORT).show()
    }

    private fun Fragment.viewLifecycleOwnerLiveScopeLaunch(block: suspend () -> Unit) {
        // Use the activity scope so a fix started from a dialog still finishes after the dialog closes.
        requireActivity().lifecycleScope.launch { block() }
    }
}
