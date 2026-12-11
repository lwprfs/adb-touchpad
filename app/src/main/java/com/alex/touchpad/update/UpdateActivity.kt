package com.alex.touchpad.update

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.BuildConfig
import com.alex.touchpad.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * Update screen: check, download and install. Channel, installer and interval are chosen in
 * Settings › App updates; this page only shows them.
 */
class UpdateActivity : AppCompatActivity() {
    private lateinit var prefs: UpdatePrefs
    private lateinit var icon: ImageView
    private lateinit var headline: TextView
    private lateinit var detail: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var checkButton: MaterialButton
    private lateinit var installButton: MaterialButton
    private lateinit var notesLabel: View
    private lateinit var notesCard: MaterialCardView
    private lateinit var notes: TextView
    private lateinit var sourceSummary: TextView
    private var available: UpdateInfo? = null
    private var downloaded: File? = null
    private var job: Job? = null

    private enum class Tone(@DrawableRes val background: Int, val tint: Int) {
        INFO(R.drawable.bg_icon_circle_info, R.color.badge_info_fg),
        SUCCESS(R.drawable.bg_icon_circle_success, R.color.badge_success_fg),
        WARNING(R.drawable.bg_icon_circle_warning, R.color.badge_warning_fg),
        ERROR(R.drawable.bg_icon_circle_error, R.color.badge_error_fg),
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_update)
        prefs = UpdatePrefs(this)
        icon = findViewById(R.id.updateIcon)
        headline = findViewById(R.id.updateHeadline)
        detail = findViewById(R.id.updateDetail)
        progress = findViewById(R.id.updateProgress)
        checkButton = findViewById(R.id.updateCheckButton)
        installButton = findViewById(R.id.updateInstallButton)
        notesLabel = findViewById(R.id.updateNotesLabel)
        notesCard = findViewById(R.id.updateNotesCard)
        notes = findViewById(R.id.updateNotes)
        sourceSummary = findViewById(R.id.updateSourceSummary)
        findViewById<View>(R.id.updateBackButton).setOnClickListener { finish() }
        checkButton.setOnClickListener { check() }
        installButton.setOnClickListener { downloadAndInstall() }
        check()
    }

    override fun onResume() {
        super.onResume()
        // The user may have changed channel/installer in Settings while this page was in the background.
        sourceSummary.text = getString(
            R.string.update_source_summary,
            prefs.channel.label,
            prefs.installer.label,
            prefs.interval.label,
        )
    }

    private fun show(tone: Tone, @DrawableRes iconRes: Int, title: String, body: String?) {
        icon.setBackgroundResource(tone.background)
        icon.setImageResource(iconRes)
        icon.imageTintList = android.content.res.ColorStateList.valueOf(ContextCompat.getColor(this, tone.tint))
        headline.text = title
        detail.text = body
        detail.isVisible = !body.isNullOrEmpty()
    }

    private fun showNotes(text: String?) {
        val visible = !text.isNullOrBlank()
        notes.text = text
        notesLabel.isVisible = visible
        notesCard.isVisible = visible
    }

    private fun installed() = getString(R.string.update_current, BuildConfig.VERSION_NAME)

    private fun launchTask(block: suspend () -> Unit) {
        job?.cancel()
        job = lifecycleScope.launch {
            checkButton.isEnabled = false
            installButton.isEnabled = false
            try {
                block()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Exception) {
                show(
                    Tone.ERROR, R.drawable.ic_ui_error,
                    getString(R.string.update_failed, error.message ?: error.javaClass.simpleName),
                    installed(),
                )
                checkButton.setText(R.string.update_retry)
            }
            progress.isVisible = false
            checkButton.isEnabled = true
            installButton.isEnabled = true
        }
    }

    private fun check() = launchTask {
        available = null
        downloaded = null
        installButton.isVisible = false
        showNotes(null)
        checkButton.setText(R.string.update_check)
        show(Tone.INFO, R.drawable.ic_ui_refresh, getString(R.string.update_checking), installed())
        val info = AppUpdater.check(prefs.channel)
        prefs.lastCheck = System.currentTimeMillis()
        if (info.isNewer) {
            available = info
            installButton.isVisible = true
            show(Tone.WARNING, R.drawable.ic_ui_info, getString(R.string.update_available, info.versionName), installed())
            showNotes(info.notes)
        } else {
            show(Tone.SUCCESS, R.drawable.ic_ui_check_circle, getString(R.string.update_latest), installed())
        }
    }

    private fun downloadAndInstall() = launchTask {
        val info = available ?: return@launchTask
        val apk = downloaded?.takeIf { it.exists() } ?: kotlin.run {
            progress.isVisible = true
            progress.setProgressCompat(0, false)
            show(Tone.INFO, R.drawable.ic_ui_refresh, getString(R.string.update_downloading, info.versionName), installed())
            AppUpdater.download(this, info) { progress.setProgressCompat(it, true) }
        }.also { downloaded = it }
        show(Tone.INFO, R.drawable.ic_ui_refresh, getString(R.string.update_installing), installed())
        if (prefs.installer == UpdateInstallerType.SHIZUKU) {
            AppUpdater.installWithShizuku(apk)
        } else {
            installWithSystem(apk)
        }
    }

    private fun installWithSystem(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            show(Tone.WARNING, R.drawable.ic_ui_warning, getString(R.string.update_allow_install), installed())
            startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            return
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.updates", apk)
        startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }
}
