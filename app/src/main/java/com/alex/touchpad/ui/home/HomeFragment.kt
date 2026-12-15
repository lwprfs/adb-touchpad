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
import com.alex.touchpad.ui.status.IssueFixHandler
import com.alex.touchpad.ui.status.RuntimePhase
import com.alex.touchpad.ui.status.RuntimeStatus
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.launch

/** Dashboard: overall status, setup warning, mode selection and Start/Stop. */
class HomeFragment : Fragment(R.layout.fragment_home) {

    private val viewModel: HomeViewModel by viewModels()
    private val fixes = IssueFixHandler(this)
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
    private lateinit var statusAction: MaterialButton
    private lateinit var infoCapture: StatusBadge
    private lateinit var infoOverlay: StatusBadge
    private var currentFix: com.alex.touchpad.ui.status.IssueFix? = null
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
        statusAction = view.findViewById(R.id.homeStatusAction)
        infoCapture = view.findViewById(R.id.homeInfoCapture)
        infoOverlay = view.findViewById(R.id.homeInfoOverlay)
        statusAction.setOnClickListener { currentFix?.let { fixes.perform(it) } }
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
        val runtime = state.runtime
        val phase = runtime.phase
        val session = state.captureActive
        val selectedLabel = modeName(state.mode)
        val runningLabel = modeName(state.runningMode)

        // One status, derived once: header badge, status card, action and progress all come from `runtime`.
        val look = lookFor(runtime)
        val title = getString(runtime.titleRes)
        val description = getString(runtime.descriptionRes, runtime.descriptionArg ?: runningLabel)
        currentFix = runtime.fix
        statusCard.setLeadingIcon(look.icon, look.kind)
        statusCard.setTitle(title)
        statusCard.setSubtitle(description)
        statusCard.setBadge(look.kind, title)
        statusProgress.isVisible = runtime.showProgress
        headerBadge.setBadge(look.kind, title)
        statusAction.isVisible = runtime.fix != null
        runtime.fix?.let { statusAction.setText(it.labelRes) }

        // Warning card: the same issue list the diagnostics sheet shows.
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

        // Mode selection: locked for as long as any session exists (also while starting/stopping).
        modeFullscreen.setModeSelected(state.mode == OperatingMode.FULLSCREEN)
        modeTouchpad.setModeSelected(state.mode == OperatingMode.TOUCHPAD)
        modeFullscreen.isEnabled = !session
        modeTouchpad.isEnabled = !session
        modeLockedHint.isVisible = session

        // Start / stop
        startButton.isVisible = !session
        stopButton.isVisible = session
        stopButton.isEnabled = phase != RuntimePhase.STOPPING
        startButton.isEnabled = !state.starting
        startButton.setText(
            when {
                state.starting -> R.string.home_connecting
                state.mode == OperatingMode.FULLSCREEN -> R.string.home_start_fullscreen
                else -> R.string.home_start_touchpad
            },
        )
        startHint.isVisible = !session && status.blockingIssues.isNotEmpty()
        if (startHint.isVisible) {
            startHint.setText(R.string.home_start_blocked_hint)
        }

        // Session card: "active" styling only when the resolved phase is ACTIVE; otherwise the real phase.
        activeCard.isVisible = session
        if (session) {
            activeCard.setLeadingIcon(
                if (state.runningMode == OperatingMode.FULLSCREEN) R.drawable.ic_ui_fullscreen else R.drawable.ic_ui_touchpad,
                look.kind,
            )
            activeCard.setBadge(look.kind, title)
            activeCard.setSubtitle(runningLabel)
            activeText.text = if (phase == RuntimePhase.ACTIVE) {
                getString(R.string.home_active_text, runningLabel)
            } else {
                description
            }
            resetPadButton.isVisible = state.runningMode == OperatingMode.TOUCHPAD
        }

        // Quick info: separate facts, each with text (not only colour).
        val expectedRunning = session
        infoConnection.setBadge(
            when {
                status.adbConnected -> BadgeKind.SUCCESS
                expectedRunning -> BadgeKind.ERROR
                else -> BadgeKind.INACTIVE
            },
            getString(if (status.adbConnected) R.string.info_connected else R.string.info_not_connected),
        )
        infoAccessibility.setBadge(
            when {
                status.accessibilityOk -> BadgeKind.SUCCESS
                status.accessibilityEnabled -> BadgeKind.WARNING
                else -> BadgeKind.ERROR
            },
            getString(
                when {
                    status.accessibilityOk -> R.string.info_enabled
                    status.accessibilityEnabled -> R.string.info_not_running
                    else -> R.string.info_disabled
                },
            ),
        )
        infoOverlay.setBadge(
            if (status.overlayAttached) BadgeKind.SUCCESS else BadgeKind.INACTIVE,
            getString(if (status.overlayAttached) R.string.info_attached else R.string.info_not_attached),
        )
        val (captureKind, captureLabel) = when (phase) {
            RuntimePhase.ACTIVE -> BadgeKind.SUCCESS to R.string.info_capturing
            RuntimePhase.STARTING -> BadgeKind.INFO to R.string.info_capture_starting
            RuntimePhase.STOPPING -> BadgeKind.INFO to R.string.info_capture_stopping
            RuntimePhase.DEGRADED, RuntimePhase.ERROR ->
                if (session) BadgeKind.WARNING to R.string.info_not_capturing else BadgeKind.INACTIVE to R.string.info_capture_stopped
            else -> BadgeKind.INACTIVE to R.string.info_capture_stopped
        }
        infoCapture.setBadge(captureKind, getString(captureLabel))
        infoMode.text = if (session && state.runningMode != state.mode) {
            getString(R.string.home_info_mode_switching, runningLabel, selectedLabel)
        } else {
            selectedLabel
        }
        val summary = state.summary
        infoConfig.text = if (state.mode == OperatingMode.TOUCHPAD) {
            getString(R.string.home_config_touchpad, summary.widthPercent, summary.heightPercent, summary.opacityPercent)
        } else if (summary.keepEdgesEnabled) {
            getString(R.string.home_config_fullscreen_edges, summary.zonesPortrait.left, summary.zonesPortrait.top, summary.zonesPortrait.right, summary.zonesPortrait.bottom)
        } else {
            getString(R.string.home_config_fullscreen_plain)
        }
    }

    /** Semantic colour + icon per phase. Green (SUCCESS) is used only for ACTIVE. */
    private fun lookFor(runtime: RuntimeStatus): StatusLook = when (runtime.phase) {
        RuntimePhase.CHECKING -> StatusLook(R.drawable.ic_ui_clock, BadgeKind.PENDING)
        RuntimePhase.SETUP_REQUIRED -> StatusLook(R.drawable.ic_ui_warning, BadgeKind.WARNING)
        RuntimePhase.STOPPED -> StatusLook(R.drawable.ic_ui_stop, BadgeKind.INACTIVE)
        RuntimePhase.STARTING -> StatusLook(R.drawable.ic_ui_refresh, BadgeKind.INFO)
        RuntimePhase.ACTIVE -> StatusLook(R.drawable.ic_ui_touchpad, BadgeKind.SUCCESS)
        RuntimePhase.DEGRADED -> StatusLook(R.drawable.ic_ui_warning, BadgeKind.WARNING)
        RuntimePhase.ERROR -> StatusLook(R.drawable.ic_ui_error, BadgeKind.ERROR)
        RuntimePhase.STOPPING -> StatusLook(R.drawable.ic_ui_refresh, BadgeKind.INFO)
    }

    private data class StatusLook(val icon: Int, val kind: BadgeKind)
}
