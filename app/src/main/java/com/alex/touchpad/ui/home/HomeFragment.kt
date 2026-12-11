package com.alex.touchpad.ui.home

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.ImageButton
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.alex.touchpad.R
import com.alex.touchpad.ui.AppTab
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.ui.components.ModeSelectionCard
import com.alex.touchpad.ui.components.StatusBadge
import com.alex.touchpad.ui.components.StatusCard
import com.alex.touchpad.ui.navigator
import com.alex.touchpad.ui.setup.SetupDiagnosticFragment
import com.alex.touchpad.ui.status.OperatingMode
import com.alex.touchpad.ui.status.OverallState
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch

/** Dashboard: overall status, setup warning, mode selection and Start/Stop. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val viewModel: HomeViewModel by viewModels()
    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private lateinit var headerBadge: StatusBadge
    private lateinit var statusCard: StatusCard
    private lateinit var statusProgress: LinearProgressIndicator
    private lateinit var warningCard: View
    private lateinit var warningTitle: TextView
    private lateinit var warningText: TextView
    private lateinit var modeFullscreen: ModeSelectionCard
    private lateinit var modeTouchpad: ModeSelectionCard
    private lateinit var modeLockedHint: TextView
    private lateinit var startButton: MaterialButton
    private lateinit var stopButton: MaterialButton
    private lateinit var startHint: TextView
    private lateinit var activeCard: StatusCard
    private lateinit var activeText: TextView
    private lateinit var resetPadButton: MaterialButton
    private lateinit var infoConnection: StatusBadge
    private lateinit var infoAccessibility: StatusBadge
    private lateinit var infoMode: TextView
    private lateinit var infoConfig: TextView

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        headerBadge = view.findViewById(R.id.homeHeaderBadge)
        statusCard = view.findViewById(R.id.homeStatusCard)
        statusProgress = view.findViewById(R.id.homeStatusProgress)
        warningCard = view.findViewById(R.id.homeWarningCard)
        warningTitle = view.findViewById(R.id.homeWarningTitle)
        warningText = view.findViewById(R.id.homeWarningText)
        modeFullscreen = view.findViewById(R.id.homeModeFullscreen)
        modeTouchpad = view.findViewById(R.id.homeModeTouchpad)
        modeLockedHint = view.findViewById(R.id.homeModeLockedHint)
        startButton = view.findViewById(R.id.homeStartButton)
        stopButton = view.findViewById(R.id.homeStopButton)
        startHint = view.findViewById(R.id.homeStartHint)
        activeCard = view.findViewById(R.id.homeActiveCard)
        activeText = view.findViewById(R.id.homeActiveText)
        resetPadButton = view.findViewById(R.id.homeResetPadButton)
        infoConnection = view.findViewById(R.id.homeInfoConnection)
        infoAccessibility = view.findViewById(R.id.homeInfoAccessibility)
        infoMode = view.findViewById(R.id.homeInfoMode)
        infoConfig = view.findViewById(R.id.homeInfoConfig)

        modeFullscreen.bind(
            R.drawable.ic_ui_fullscreen,
            R.string.mode_fullscreen_title,
            R.string.mode_fullscreen_description,
            listOf(R.string.mode_fullscreen_h1, R.string.mode_fullscreen_h2),
        )
        modeTouchpad.bind(
            R.drawable.ic_ui_touchpad,
            R.string.mode_touchpad_title,
            R.string.mode_touchpad_description,
            listOf(R.string.mode_touchpad_h1, R.string.mode_touchpad_h2),
        )
        modeFullscreen.setOnClickListener { viewModel.selectMode(OperatingMode.FULLSCREEN) }
        modeTouchpad.setOnClickListener { viewModel.selectMode(OperatingMode.TOUCHPAD) }

        view.findViewById<ImageButton>(R.id.homeSettingsButton).setOnClickListener {
            navigator()?.showTab(AppTab.SETTINGS)
        }
        warningCard.setOnClickListener { showDiagnostics() }
        startButton.setOnClickListener {
            requestNotificationsIfNeeded()
            viewModel.onPrimaryAction()
        }
        stopButton.setOnClickListener { viewModel.onPrimaryAction() }
        view.findViewById<View>(R.id.homeEmergencyButton).setOnClickListener { viewModel.emergencyStop() }
        resetPadButton.setOnClickListener { viewModel.resetWindowPosition() }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect(::render) }
                launch { viewModel.eventFlow.collect(::handleEvent) }
            }
        }
    }

    private fun requestNotificationsIfNeeded() {
        val ctx = context ?: return
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun showDiagnostics() {
        if (parentFragmentManager.findFragmentByTag(SetupDiagnosticFragment.TAG) == null) {
            SetupDiagnosticFragment().show(parentFragmentManager, SetupDiagnosticFragment.TAG)
        }
    }

    private fun handleEvent(event: HomeEvent) {
        when (event) {
            HomeEvent.ShowDiagnostics -> showDiagnostics()
            is HomeEvent.Message -> Toast.makeText(requireContext(), event.resId, Toast.LENGTH_LONG).show()
        }
    }

    private fun modeName(mode: OperatingMode): String = getString(
        if (mode == OperatingMode.FULLSCREEN) R.string.mode_fullscreen_title else R.string.mode_touchpad_title,
    )

    private fun render(state: HomeUiState) {
        val status = state.status
        val overall = state.overall
        val active = state.captureActive
        val modeLabel = modeName(state.mode)

        // Overall status
        val (icon, kind, titleRes, descText) = when (overall) {
            OverallState.CHECKING -> StatusLook(R.drawable.ic_ui_clock, BadgeKind.PENDING, R.string.state_checking, getString(R.string.state_checking_desc))
            OverallState.NOT_CONFIGURED -> StatusLook(R.drawable.ic_ui_warning, BadgeKind.WARNING, R.string.state_not_configured, getString(R.string.state_not_configured_desc))
            OverallState.DISCONNECTED -> StatusLook(R.drawable.ic_ui_link, BadgeKind.INACTIVE, R.string.state_disconnected, getString(R.string.state_disconnected_desc))
            OverallState.CONNECTING -> StatusLook(R.drawable.ic_ui_refresh, BadgeKind.PENDING, R.string.state_connecting, getString(R.string.state_connecting_desc))
            OverallState.READY -> StatusLook(R.drawable.ic_ui_check_circle, BadgeKind.SUCCESS, R.string.state_ready, getString(R.string.state_ready_desc))
            OverallState.ACTIVE -> StatusLook(R.drawable.ic_ui_touchpad, BadgeKind.ACTIVE, R.string.state_active, getString(R.string.state_active_desc, modeLabel))
            OverallState.ERROR -> StatusLook(R.drawable.ic_ui_error, BadgeKind.ERROR, R.string.state_error, errorDescription(state))
        }
        val title = getString(titleRes)
        statusCard.setLeadingIcon(icon, kind)
        statusCard.setTitle(title)
        statusCard.setSubtitle(descText)
        statusCard.setBadge(kind, title)
        statusProgress.isVisible = overall == OverallState.CONNECTING
        headerBadge.setBadge(kind, title)

        // Warning card
        val attention = status.attentionIssues
        warningCard.isVisible = attention.isNotEmpty()
        if (attention.isNotEmpty()) {
            warningTitle.text = resources.getQuantityString(R.plurals.home_warning_title, attention.size, attention.size)
            warningText.text = getString(
                R.string.home_warning_text,
                attention.take(2).joinToString(", ") { getString(it.title) } +
                    if (attention.size > 2) ", …" else "",
            )
        }

        // Mode selection
        modeFullscreen.setModeSelected(state.mode == OperatingMode.FULLSCREEN)
        modeTouchpad.setModeSelected(state.mode == OperatingMode.TOUCHPAD)
        modeFullscreen.isEnabled = !active
        modeTouchpad.isEnabled = !active
        modeLockedHint.isVisible = active

        // Start / stop
        startButton.isVisible = !active
        stopButton.isVisible = active
        startButton.isEnabled = !state.starting
        startButton.setText(
            when {
                state.starting -> R.string.home_connecting
                state.mode == OperatingMode.FULLSCREEN -> R.string.home_start_fullscreen
                else -> R.string.home_start_touchpad
            },
        )
        val blocking = status.blockingIssues
        startHint.isVisible = !active && blocking.isNotEmpty()
        if (startHint.isVisible) {
            startHint.setText(R.string.home_start_blocked_hint)
        }

        // Active session
        activeCard.isVisible = active
        if (active) {
            activeCard.setLeadingIcon(
                if (state.mode == OperatingMode.FULLSCREEN) R.drawable.ic_ui_fullscreen else R.drawable.ic_ui_touchpad,
                BadgeKind.ACTIVE,
            )
            activeCard.setBadge(BadgeKind.ACTIVE)
            activeCard.setSubtitle(modeLabel)
            activeText.text = getString(R.string.home_active_text, modeLabel)
            resetPadButton.isVisible = state.mode == OperatingMode.TOUCHPAD
        }

        // Quick info
        infoConnection.setBadge(
            if (status.adbConnected) BadgeKind.SUCCESS else BadgeKind.INACTIVE,
            getString(if (status.adbConnected) R.string.info_connected else R.string.info_not_connected),
        )
        infoAccessibility.setBadge(
            if (status.accessibilityOk) BadgeKind.SUCCESS else BadgeKind.ERROR,
            getString(if (status.accessibilityOk) R.string.info_enabled else R.string.info_disabled),
        )
        infoMode.text = modeLabel
        val summary = state.summary
        infoConfig.text = if (state.mode == OperatingMode.TOUCHPAD) {
            getString(R.string.home_config_touchpad, summary.widthPercent, summary.heightPercent, summary.opacityPercent)
        } else if (summary.keepEdgesEnabled) {
            getString(R.string.home_config_fullscreen_edges, summary.zonesPortrait.left, summary.zonesPortrait.top, summary.zonesPortrait.right, summary.zonesPortrait.bottom)
        } else {
            getString(R.string.home_config_fullscreen_plain)
        }
    }

    private fun errorDescription(state: HomeUiState): String {
        val status = state.status
        return when {
            status.isFaulted -> getString(R.string.state_error_fault)
            status.backendError != null -> getString(R.string.state_error_backend, status.backendError)
            else -> getString(R.string.state_error_generic)
        }
    }

    private data class StatusLook(val icon: Int, val kind: BadgeKind, val title: Int, val description: String)
}
