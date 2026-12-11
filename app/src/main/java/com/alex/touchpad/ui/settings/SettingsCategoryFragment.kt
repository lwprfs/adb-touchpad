package com.alex.touchpad.ui.settings

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.R
import com.alex.touchpad.ui.appContainer
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Job

/** One dedicated screen showing only the settings of a single category. */
class SettingsCategoryFragment : Fragment(R.layout.fragment_settings_category), ConfigIo {

    val categoryId: String get() = requireArguments().getString(ARG_CATEGORY).orEmpty()

    private var bindJob: Job? = null
    private var pendingExportName: String? = null

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val fileName = pendingExportName
        pendingExportName = null
        if (uri == null || fileName == null) return@registerForActivityResult
        val ctx = context ?: return@registerForActivityResult
        val content = appContainer().settingsRepository.exportCurrentConfigAsIni()
        val exported = runCatching {
            ctx.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(content) }
                ?: error("Unable to open export destination")
        }.isSuccess
        val message = if (exported) getString(R.string.export_config_success, fileName) else getString(R.string.export_config_failed)
        Toast.makeText(ctx, message, Toast.LENGTH_LONG).show()
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        val ctx = context ?: return@registerForActivityResult
        val text = runCatching {
            ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (text == null) {
            Toast.makeText(ctx, R.string.import_config_read_failed, Toast.LENGTH_LONG).show()
            return@registerForActivityResult
        }
        val result = ConfigImporter.import(text, appContainer().settingsRepository)
        showImportResult(result)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val category = SettingsCatalog.find(categoryId)
        if (category == null) {
            (parentFragment as? SettingsFragment)?.handleBack()
            return
        }
        view.findViewById<ImageView>(R.id.categoryHeaderIcon).setImageResource(category.iconRes)
        view.findViewById<TextView>(R.id.categoryHeaderTitle).setText(category.titleRes)
        view.findViewById<TextView>(R.id.categoryHeaderDescription).setText(category.descriptionRes)
        view.findViewById<View>(R.id.categoryBackButton).setOnClickListener {
            (parentFragment as? SettingsFragment)?.handleBack()
        }
        buildContent(category)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation does not recreate the activity; rebuild so orientation-dependent rows (calibration) update.
        val category = SettingsCatalog.find(categoryId) ?: return
        if (view != null) buildContent(category)
    }

    private fun buildContent(category: SettingsCategory) {
        val root = view ?: return
        bindJob?.cancel()
        val job = Job(viewLifecycleOwner.lifecycleScope.coroutineContext[Job])
        bindJob = job
        val content = root.findViewById<LinearLayout>(R.id.categoryContent)
        content.removeAllViews()
        val binder = SettingsItemBinder(
            fragment = this,
            actionContext = SettingsActionContext(this, appContainer(), this),
            jobParent = job,
        )
        category.sections.forEach { binder.addSection(content, it) }
    }

    override fun onDestroyView() {
        bindJob?.cancel()
        bindJob = null
        super.onDestroyView()
    }

    // ---- ConfigIo -------------------------------------------------------------------------------

    override fun exportConfig() {
        val fileName = "adb-touchpad-config-${System.currentTimeMillis()}.ini"
        pendingExportName = fileName
        exportLauncher.launch(fileName)
    }

    override fun importConfig() {
        importLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
    }

    private fun showImportResult(result: ConfigImporter.Result) {
        val ctx = context ?: return
        val message = if (!result.recognised) {
            getString(R.string.import_config_nothing)
        } else {
            val base = getString(R.string.import_config_summary, result.applied, result.rejected.size, result.unknown)
            if (result.rejected.isEmpty()) base else base + "\n\n" + getString(R.string.import_config_rejected, result.rejected.take(MAX_LISTED).joinToString("\n"))
        }
        MaterialAlertDialogBuilder(ctx)
            .setTitle(R.string.import_config_title)
            .setMessage(message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    companion object {
        private const val ARG_CATEGORY = "category"
        private const val MAX_LISTED = 8

        fun newInstance(categoryId: String) = SettingsCategoryFragment().apply {
            arguments = Bundle().apply { putString(ARG_CATEGORY, categoryId) }
        }
    }
}
