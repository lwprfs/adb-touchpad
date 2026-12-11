package com.alex.touchpad.ui.setup

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.alex.touchpad.R
import com.alex.touchpad.ui.appContainer
import com.alex.touchpad.ui.components.BadgeKind
import com.alex.touchpad.ui.components.StatusBadge
import com.alex.touchpad.ui.status.IssueSeverity
import com.alex.touchpad.ui.status.IssueFixHandler
import com.alex.touchpad.ui.status.SetupIssue
import com.alex.touchpad.ui.status.SystemStatus
import com.alex.touchpad.ui.status.SystemStatusMonitor
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.launch

/**
 * Explains every current problem: what is wrong, why it matters, how to fix it, which Android
 * settings page to open and whether a re-check is needed. Updates live while open.
 */
class SetupDiagnosticFragment : BottomSheetDialogFragment() {

    private val fixes = IssueFixHandler(this, onNavigatedAway = { dismissAllowingStateLoss() })

    override fun getTheme(): Int = com.google.android.material.R.style.Theme_Material3_DayNight_BottomSheetDialog

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        inflater.inflate(R.layout.sheet_diagnostics, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val monitor = SystemStatusMonitor(requireContext(), appContainer())
        view.findViewById<View>(R.id.diagCloseButton).setOnClickListener { dismissAllowingStateLoss() }
        val recheck = view.findViewById<MaterialButton>(R.id.diagRecheckButton)
        recheck.setOnClickListener { render(view, monitor.read()) }

        (dialog as? com.google.android.material.bottomsheet.BottomSheetDialog)?.behavior?.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }

        render(view, monitor.read())
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                monitor.observe().collect { render(view, it) }
            }
        }
    }

    private fun render(root: View, status: SystemStatus) {
        val issues = status.issues
        val list = root.findViewById<LinearLayout>(R.id.diagIssues)
        val subtitle = root.findViewById<TextView>(R.id.diagSubtitle)
        list.removeAllViews()
        if (issues.isEmpty()) {
            subtitle.setText(R.string.diag_all_good)
            return
        }
        subtitle.text = resources.getQuantityString(R.plurals.diag_subtitle, issues.size, issues.size)
        val inflater = LayoutInflater.from(root.context)
        issues.forEach { issue -> list.addView(createIssueView(inflater, list, issue)) }
    }

    private fun createIssueView(inflater: LayoutInflater, parent: ViewGroup, issue: SetupIssue): View {
        val card = inflater.inflate(R.layout.item_issue, parent, false)
        card.findViewById<TextView>(R.id.issueTitle).setText(issue.title)
        card.findViewById<TextView>(R.id.issueProblem).setText(issue.problem)
        card.findViewById<TextView>(R.id.issueWhy).setText(issue.why)
        card.findViewById<TextView>(R.id.issueFix).setText(issue.howToFix)
        card.findViewById<View>(R.id.issueRecheck).isVisible = issue.needsRecheck
        card.findViewById<StatusBadge>(R.id.issueBadge).apply {
            when (issue.severity) {
                IssueSeverity.ERROR -> setBadge(BadgeKind.ERROR, context.getString(R.string.badge_required))
                IssueSeverity.WARNING -> setBadge(BadgeKind.WARNING)
                IssueSeverity.INFO -> setBadge(BadgeKind.RECOMMENDED)
            }
        }
        val actions = card.findViewById<LinearLayout>(R.id.issueActions)
        issue.fixes.forEach { fix ->
            val button = MaterialButton(
                requireContext(),
                null,
                com.google.android.material.R.attr.materialButtonOutlinedStyle,
            ).apply {
                setText(fix.labelRes)
                setOnClickListener { fixes.perform(fix) }
            }
            actions.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }
        actions.isVisible = issue.fixes.isNotEmpty()
        return card
    }

    companion object {
        const val TAG = "setup_diagnostics"
    }
}
