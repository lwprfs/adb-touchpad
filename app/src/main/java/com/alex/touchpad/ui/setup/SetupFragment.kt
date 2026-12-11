package com.alex.touchpad.ui.setup

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.alex.touchpad.R
import com.alex.touchpad.backend.ShizukuShell
import com.google.android.material.materialswitch.MaterialSwitch
import rikka.shizuku.Shizuku
import com.alex.touchpad.ui.AppTab
import com.alex.touchpad.ui.HelpActivity
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.ui.components.StatusBadge
import com.alex.touchpad.ui.components.StatusCard
import com.alex.touchpad.ui.navigator
import com.alex.touchpad.ui.status.IssueFix
import com.alex.touchpad.ui.status.IssueFixHandler
import com.alex.touchpad.ui.status.SystemStatus
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch

/** Guided setup: compatibility, developer options, pairing, accessibility, backend connection. */
class SetupFragment : Fragment(R.layout.fragment_setup) {

    private val viewModel: SetupViewModel by viewModels()
    private val fixes = IssueFixHandler(this)

    private lateinit var summaryCard: StatusCard
    private lateinit var progress: LinearProgressIndicator
    private lateinit var continueButton: MaterialButton
    private lateinit var viewIssuesButton: MaterialButton
    private lateinit var compatCard: StatusCard
    private lateinit var compatRows: LinearLayout
    private lateinit var notificationsButton: MaterialButton
    private lateinit var devCard: StatusCard
    private lateinit var devRows: LinearLayout
    private lateinit var openAboutButton: MaterialButton
    private lateinit var pairCard: StatusCard
    private lateinit var portLayout: TextInputLayout
    private lateinit var portInput: TextInputEditText
    private lateinit var codeLayout: TextInputLayout
    private lateinit var codeInput: TextInputEditText
    private lateinit var pairProgress: LinearProgressIndicator
    private lateinit var pairButton: MaterialButton
    private lateinit var pairResultBadge: StatusBadge
    private lateinit var pairResultText: TextView
    private lateinit var a11yCard: StatusCard
    private lateinit var backendCard: StatusCard
    private lateinit var backendRows: LinearLayout
    private lateinit var backendProgress: LinearProgressIndicator
    private lateinit var connectButton: MaterialButton
    private lateinit var daemonButton: MaterialButton
    private lateinit var backendResult: TextView

    private var lastPairSuccessCounter = -1

    private lateinit var shizukuCard: StatusCard
    private lateinit var shizukuSwitch: MaterialSwitch
    private lateinit var shizukuRows: LinearLayout
    private lateinit var shizukuButton: MaterialButton
    private var lastStatus: SystemStatus? = null
    private var lastState: SetupUiState? = null

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, result ->
        val message = if (result == PackageManager.PERMISSION_GRANTED) R.string.shizuku_granted else R.string.shizuku_denied
        context?.let { Toast.makeText(it, message, Toast.LENGTH_LONG).show() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Shizuku.addRequestPermissionResultListener(permissionListener)
    }

    override fun onDestroy() {
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        super.onDestroy()
    }

    private fun onShizukuButton() {
        if (ShizukuShell.isRunning()) {
            runCatching { Shizuku.requestPermission(4201) }
            return
        }
        val launch = requireContext().packageManager.getLaunchIntentForPackage(ShizukuShell.PACKAGE)
        val intent = launch ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/"))
        runCatching { startActivity(intent) }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        summaryCard = view.findViewById(R.id.setupSummaryCard)
        progress = view.findViewById(R.id.setupProgress)
        continueButton = view.findViewById(R.id.setupContinueButton)
        viewIssuesButton = view.findViewById(R.id.setupViewIssuesButton)
        compatCard = view.findViewById(R.id.setupCompatCard)
        compatRows = view.findViewById(R.id.setupCompatRows)
        notificationsButton = view.findViewById(R.id.setupNotificationsButton)
        devCard = view.findViewById(R.id.setupDevCard)
        devRows = view.findViewById(R.id.setupDevRows)
        openAboutButton = view.findViewById(R.id.setupOpenAboutButton)
        pairCard = view.findViewById(R.id.setupPairCard)
        portLayout = view.findViewById(R.id.setupPortLayout)
        portInput = view.findViewById(R.id.setupPortInput)
        codeLayout = view.findViewById(R.id.setupCodeLayout)
        codeInput = view.findViewById(R.id.setupCodeInput)
        pairProgress = view.findViewById(R.id.setupPairProgress)
        pairButton = view.findViewById(R.id.setupPairButton)
        pairResultBadge = view.findViewById(R.id.setupPairResultBadge)
        pairResultText = view.findViewById(R.id.setupPairResultText)
        a11yCard = view.findViewById(R.id.setupA11yCard)
        backendCard = view.findViewById(R.id.setupBackendCard)
        backendRows = view.findViewById(R.id.setupBackendRows)
        backendProgress = view.findViewById(R.id.setupBackendProgress)
        connectButton = view.findViewById(R.id.setupConnectButton)
        daemonButton = view.findViewById(R.id.setupDaemonButton)
        backendResult = view.findViewById(R.id.setupBackendResult)

        shizukuCard = view.findViewById(R.id.setupShizukuCard)
        shizukuSwitch = view.findViewById(R.id.setupShizukuSwitch)
        shizukuRows = view.findViewById(R.id.setupShizukuRows)
        shizukuButton = view.findViewById(R.id.setupShizukuButton)
        shizukuSwitch.isChecked = ShizukuShell.isEnabled(requireContext())
        shizukuSwitch.setOnCheckedChangeListener { _, checked ->
            ShizukuShell.setEnabled(requireContext(), checked)
            if (checked && ShizukuShell.isRunning() && !ShizukuShell.isReady()) onShizukuButton()
            // Redraw at once; the status monitor catches up within a second.
            lastState?.let { state ->
                render(state.copy(status = state.status.copy(shizukuMode = checked, shizukuReady = ShizukuShell.isReady())))
            }
        }
        shizukuButton.setOnClickListener { onShizukuButton() }

        viewIssuesButton.setOnClickListener {
            if (parentFragmentManager.findFragmentByTag(SetupDiagnosticFragment.TAG) == null) {
                SetupDiagnosticFragment().show(parentFragmentManager, SetupDiagnosticFragment.TAG)
            }
        }
        continueButton.setOnClickListener {
            if (viewModel.markSetupComplete()) {
                navigator()?.showTab(AppTab.HOME)
            }
        }
        notificationsButton.setOnClickListener { fixes.perform(IssueFix.REQUEST_NOTIFICATIONS) }
        openAboutButton.setOnClickListener { fixes.perform(IssueFix.OPEN_ABOUT_PHONE) }
        view.findViewById<View>(R.id.setupOpenDevButton).setOnClickListener { fixes.perform(IssueFix.OPEN_DEVELOPER_OPTIONS) }
        view.findViewById<View>(R.id.setupOpenA11yButton).setOnClickListener { fixes.perform(IssueFix.OPEN_ACCESSIBILITY) }
        view.findViewById<View>(R.id.setupOpenAppInfoButton).setOnClickListener { fixes.perform(IssueFix.OPEN_APP_INFO) }
        view.findViewById<View>(R.id.setupHelpButton).setOnClickListener {
            startActivity(Intent(requireContext(), HelpActivity::class.java))
        }
        connectButton.setOnClickListener { viewModel.connectBackend() }
        daemonButton.setOnClickListener { viewModel.launchDaemon() }
        pairButton.setOnClickListener { submitPairing() }
        codeInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submitPairing()
                true
            } else {
                false
            }
        }
        portInput.doAfterTextChanged { portLayout.error = null }
        codeInput.doAfterTextChanged { codeLayout.error = null }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState.collect(::render)
            }
        }
    }

    private fun renderShizuku(status: SystemStatus) {
        val on = status.shizukuMode
        shizukuRows.isVisible = on
        shizukuButton.isVisible = on && !status.shizukuReady
        if (!on) {
            shizukuCard.setBadge(BadgeKind.NEUTRAL, getString(R.string.info_off))
            return
        }
        shizukuCard.setBadge(
            if (status.shizukuReady) BadgeKind.SUCCESS else BadgeKind.REQUIRED,
            getString(if (status.shizukuReady) R.string.state_ready else R.string.badge_required),
        )
        clearRows(shizukuRows)
        fun row(label: Int, ok: Boolean) = addRow(
            shizukuRows, getString(label),
            if (ok) BadgeKind.SUCCESS else BadgeKind.ERROR,
            getString(if (ok) R.string.shizuku_yes else R.string.shizuku_no),
        )
        row(R.string.shizuku_row_installed, status.shizukuInstalled || status.shizukuRunning)
        row(R.string.shizuku_row_running, status.shizukuRunning)
        row(R.string.shizuku_row_permission, status.shizukuReady)
        shizukuButton.setText(
            when {
                status.shizukuRunning -> R.string.shizuku_grant
                status.shizukuInstalled -> R.string.shizuku_open
                else -> R.string.shizuku_get
            },
        )
    }

    private fun submitPairing() {
        viewModel.pair(portInput.text?.toString().orEmpty(), codeInput.text?.toString().orEmpty())
    }

    private fun clearRows(container: LinearLayout) = container.removeAllViews()

    private fun addRow(container: LinearLayout, label: String, kind: BadgeKind, badgeText: String, detail: String? = null) {
        val row = LayoutInflater.from(container.context).inflate(R.layout.view_info_row, container as ViewGroup, false)
        row.findViewById<TextView>(R.id.infoRowLabel).text = label
        row.findViewById<TextView>(R.id.infoRowDetail).apply {
            text = detail
            isVisible = !detail.isNullOrEmpty()
        }
        row.findViewById<StatusBadge>(R.id.infoRowBadge).setBadge(kind, badgeText)
        container.addView(row)
    }

    private fun onOff(on: Boolean, offKind: BadgeKind): Pair<BadgeKind, String> =
        if (on) BadgeKind.SUCCESS to getString(R.string.info_on) else offKind to getString(R.string.info_off)

    private fun render(state: SetupUiState) {
        lastState = state
        val shizuku = ShizukuShell.isEnabled(requireContext())
        val status = state.status.copy(shizukuMode = shizuku)
        renderShizuku(status)
        devCard.isVisible = !shizuku
        pairCard.isVisible = !shizuku

        // ---- Step states -------------------------------------------------------------------
        val compatOk = status.apiSupported && status.abiSupported
        val devOk = status.adbConnected || status.wirelessDebuggingEnabled
        val pairOk = status.effectivePaired == true
        val a11yOk = status.accessibilityOk
        val backendOk = status.adbConnected && status.backendRunning
        val steps = if (status.shizukuMode) {
            listOf(compatOk, status.shizukuReady, a11yOk, backendOk)
        } else {
            listOf(compatOk, devOk, pairOk, a11yOk, backendOk)
        }
        val doneCount = steps.count { it }

        fun stepKind(done: Boolean, pending: Boolean = false): BadgeKind = when {
            done -> BadgeKind.SUCCESS
            pending -> BadgeKind.PENDING
            else -> BadgeKind.WARNING
        }

        // ---- Summary -----------------------------------------------------------------------
        progress.max = steps.size
        progress.setProgressCompat(doneCount, true)
        val complete = status.setupComplete
        if (complete) {
            summaryCard.setLeadingIcon(R.drawable.ic_ui_check_circle, BadgeKind.SUCCESS)
            summaryCard.setTitle(getString(R.string.setup_complete_title))
            summaryCard.setSubtitle(getString(R.string.setup_complete_text))
            summaryCard.setBadge(BadgeKind.SUCCESS, getString(R.string.state_ready))
        } else {
            summaryCard.setLeadingIcon(R.drawable.ic_ui_setup, BadgeKind.INFO)
            summaryCard.setTitle(getString(R.string.setup_progress_title, doneCount, steps.size))
            summaryCard.setSubtitle(getString(R.string.setup_progress_text))
            summaryCard.setBadge(BadgeKind.PENDING, getString(R.string.setup_in_progress))
        }
        continueButton.isVisible = complete
        viewIssuesButton.isVisible = !complete && status.attentionIssues.isNotEmpty()

        // ---- 1. Compatibility --------------------------------------------------------------
        compatCard.setStep(1, stepKind(compatOk))
        compatCard.setBadge(if (compatOk) BadgeKind.SUCCESS else BadgeKind.ERROR, getString(if (compatOk) R.string.badge_supported else R.string.badge_unsupported))
        clearRows(compatRows)
        addRow(
            compatRows, getString(R.string.setup_row_android),
            if (status.apiSupported) BadgeKind.SUCCESS else BadgeKind.ERROR,
            getString(if (status.apiSupported) R.string.badge_supported else R.string.badge_unsupported),
            getString(R.string.setup_row_android_detail, status.androidRelease, status.apiLevel),
        )
        addRow(
            compatRows, getString(R.string.setup_row_abi),
            if (status.abiSupported) BadgeKind.SUCCESS else BadgeKind.ERROR,
            getString(if (status.abiSupported) R.string.badge_supported else R.string.badge_unsupported),
            status.deviceAbis,
        )
        if (!status.shizukuMode) {
            addRow(
                compatRows, getString(R.string.setup_row_wireless_support),
                if (status.apiSupported) BadgeKind.SUCCESS else BadgeKind.ERROR,
                getString(if (status.apiSupported) R.string.badge_supported else R.string.badge_unsupported),
                getString(R.string.setup_row_wireless_support_detail),
            )
        }
        addRow(
            compatRows, getString(R.string.setup_row_notifications),
            if (status.notificationsGranted) BadgeKind.SUCCESS else BadgeKind.RECOMMENDED,
            getString(if (status.notificationsGranted) R.string.info_granted else R.string.badge_recommended),
            getString(R.string.setup_row_notifications_detail),
        )
        notificationsButton.isVisible = !status.notificationsGranted

        // ---- 2. Developer options ----------------------------------------------------------
        devCard.setStep(2, stepKind(devOk))
        devCard.setBadge(BadgeKind.REQUIRED)
        clearRows(devRows)
        val devState = onOff(status.developerOptionsEnabled || status.adbConnected, BadgeKind.ERROR)
        addRow(devRows, getString(R.string.setup_row_dev_options), devState.first, devState.second)
        val usbState = onOff(status.usbDebuggingEnabled, BadgeKind.NEUTRAL)
        addRow(devRows, getString(R.string.setup_row_usb_debugging), usbState.first, usbState.second, getString(R.string.setup_row_usb_detail))
        val wifiState = onOff(status.wirelessDebuggingEnabled || status.adbConnected, BadgeKind.ERROR)
        addRow(devRows, getString(R.string.setup_row_wireless_debugging), wifiState.first, wifiState.second)
        openAboutButton.isVisible = !status.developerOptionsEnabled && !status.adbConnected

        // ---- 3. Pairing --------------------------------------------------------------------
        val pairing = state.pairing
        val pairPending = status.effectivePaired == null
        pairCard.setStep(3, stepKind(pairOk, pairPending))
        pairCard.setBadge(
            when {
                pairOk -> BadgeKind.SUCCESS
                pairPending -> BadgeKind.PENDING
                else -> BadgeKind.REQUIRED
            },
            when {
                pairOk -> getString(R.string.badge_paired)
                pairPending -> null
                else -> getString(R.string.badge_not_paired)
            },
        )
        portLayout.error = pairing.portError?.let { getString(it) }
        codeLayout.error = pairing.codeError?.let { getString(it) }
        pairProgress.isVisible = pairing.inProgress
        pairButton.isEnabled = !pairing.inProgress
        pairButton.setText(if (pairing.inProgress) R.string.setup_pairing_in_progress else if (pairOk) R.string.setup_pair_again else R.string.setup_pair_button)
        val result = pairing.result
        pairResultBadge.isVisible = result != null
        pairResultText.isVisible = result != null
        if (result != null) {
            pairResultBadge.setBadge(result.kind)
            pairResultText.text = result.message
        }
        if (pairing.successCounter != lastPairSuccessCounter) {
            if (lastPairSuccessCounter >= 0) {
                // The pairing code is single-use; never leave it in the field after a successful attempt.
                codeInput.setText("")
            }
            lastPairSuccessCounter = pairing.successCounter
        }

        // ---- 4. Accessibility --------------------------------------------------------------
        a11yCard.setStep(if (status.shizukuMode) 3 else 4, stepKind(a11yOk))
        a11yCard.setBadge(
            if (a11yOk) BadgeKind.SUCCESS else BadgeKind.REQUIRED,
            getString(
                when {
                    a11yOk -> R.string.info_enabled
                    status.accessibilityEnabled -> R.string.badge_not_running
                    else -> R.string.badge_required
                },
            ),
        )

        // ---- 5. Backend --------------------------------------------------------------------
        val backend = state.backend
        backendCard.setStep(if (status.shizukuMode) 4 else 5, stepKind(backendOk))
        backendCard.setBadge(
            if (backendOk) BadgeKind.SUCCESS else BadgeKind.REQUIRED,
            getString(if (backendOk) R.string.info_connected else R.string.badge_required),
        )
        clearRows(backendRows)
        val w = onOff(status.wirelessDebuggingEnabled || status.adbConnected, BadgeKind.ERROR)
        if (!status.shizukuMode) addRow(backendRows, getString(R.string.setup_row_wireless_adb), w.first, w.second)
        addRow(
            backendRows, getString(R.string.setup_row_backend),
            if (status.adbConnected) BadgeKind.SUCCESS else if (status.backendRunning) BadgeKind.INACTIVE else BadgeKind.ERROR,
            getString(if (status.adbConnected) R.string.info_connected else if (status.backendRunning) R.string.info_not_connected else R.string.info_not_running),
            status.backendError,
        )
        addRow(
            backendRows, getString(R.string.setup_row_daemon),
            if (status.daemonActive) BadgeKind.ACTIVE else BadgeKind.WARNING,
            getString(if (status.daemonActive) R.string.badge_active else R.string.badge_inactive),
            getString(R.string.setup_row_daemon_detail),
        )
        addRow(
            backendRows, getString(R.string.setup_row_accessibility),
            if (a11yOk) BadgeKind.SUCCESS else BadgeKind.ERROR,
            getString(if (a11yOk) R.string.info_enabled else R.string.info_disabled),
        )
        val canConnect = status.wirelessDebuggingEnabled && status.effectivePaired == true
        backendProgress.isVisible = backend.connecting || backend.launchingDaemon
        connectButton.isEnabled = canConnect && !backend.connecting && !status.adbConnected
        connectButton.setText(if (status.adbConnected) R.string.setup_connected_button else R.string.setup_connect_button)
        daemonButton.isEnabled = canConnect && !backend.launchingDaemon
        backendResult.isVisible = backend.result != null
        backendResult.text = backend.result?.message
    }
}
