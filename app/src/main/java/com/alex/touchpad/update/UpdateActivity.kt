package com.alex.touchpad.update

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.isVisible
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.BuildConfig
import com.alex.touchpad.R
import com.alex.touchpad.backend.ShizukuShell
import com.google.android.material.button.MaterialButton
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import rikka.shizuku.Shizuku
import java.io.File

/** Update page: check, download, install, and the channel / installer / interval choices. */
class UpdateActivity : AppCompatActivity() {
    private lateinit var prefs: UpdatePrefs
    private lateinit var status: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var checkButton: MaterialButton
    private lateinit var installButton: MaterialButton
    private var available: UpdateInfo? = null
    private var downloaded: File? = null
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = UpdatePrefs(this)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        fun text(value: String, style: Int = R.style.TextAppearance_Touchpad_Body) = TextView(this).apply {
            text = value
            setTextAppearance(style)
            setPadding(0, pad / 2, 0, 0)
            column.addView(this)
        }

        fun button(label: Int, onClick: () -> Unit) = MaterialButton(this).apply {
            setText(label)
            setOnClickListener { onClick() }
            column.addView(this, LinearLayout.LayoutParams(-1, -2))
        }

        text(getString(R.string.update_title), R.style.TextAppearance_Touchpad_ScreenTitle)
        text(getString(R.string.update_current, BuildConfig.VERSION_NAME))
        status = text("")
        progress = LinearProgressIndicator(this).apply {
            isVisible = false
            max = 100
            column.addView(this, LinearLayout.LayoutParams(-1, -2))
        }
        checkButton = button(R.string.update_check) { check() }
        installButton = button(R.string.update_download) { downloadAndInstall() }
        installButton.isVisible = false

        fun <T> choices(title: Int, values: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
            text(getString(title), R.style.TextAppearance_Touchpad_BodyStrong)
            val group = RadioGroup(this)
            values.forEach { value ->
                group.addView(RadioButton(this).apply {
                    id = View.generateViewId()
                    text = label(value)
                    isChecked = value == selected
                    setOnClickListener { onPick(value) }
                })
            }
            column.addView(group)
        }

        choices(R.string.update_channel, UpdateChannel.values().toList(), prefs.channel, { it.label }) {
            if (job?.isActive != true) {
                prefs.channel = it
                check()
            } else {
                recreate()
            }
        }
        choices(R.string.update_installer, UpdateInstallerType.values().toList(), prefs.installer, { it.label }) {
            prefs.installer = it
            if (it == UpdateInstallerType.SHIZUKU && !ShizukuShell.isReady()) {
                if (ShizukuShell.isRunning()) {
                    runCatching { Shizuku.requestPermission(4202) }
                } else {
                    status.setText(R.string.shizuku_not_running)
                }
            }
        }
        choices(R.string.update_interval, CheckInterval.values().toList(), prefs.interval, { it.label }) {
            prefs.interval = it
        }
        setContentView(ScrollView(this).apply { addView(column) })
        check()
    }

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
                status.text = getString(R.string.update_failed, error.message ?: error.javaClass.simpleName)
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
        status.setText(R.string.update_checking)
        val info = AppUpdater.check(prefs.channel)
        prefs.lastCheck = System.currentTimeMillis()
        if (info.isNewer) {
            available = info
            installButton.isVisible = true
            status.text = getString(R.string.update_available, info.versionName) + "\n\n" + info.notes
        } else {
            status.setText(R.string.update_latest)
        }
    }

    private fun downloadAndInstall() = launchTask {
        val info = available ?: return@launchTask
        val apk = downloaded?.takeIf { it.exists() } ?: kotlin.run {
            progress.isVisible = true
            status.text = getString(R.string.update_downloading, info.versionName)
            AppUpdater.download(this, info) { progress.setProgressCompat(it, true) }
        }.also { downloaded = it }
        status.setText(R.string.update_installing)
        if (prefs.installer == UpdateInstallerType.SHIZUKU) {
            AppUpdater.installWithShizuku(apk)
        } else {
            installWithSystem(apk)
        }
    }

    private fun installWithSystem(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            status.setText(R.string.update_allow_install)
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
