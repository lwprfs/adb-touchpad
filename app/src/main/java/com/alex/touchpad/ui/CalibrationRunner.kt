package com.alex.touchpad.ui

import android.app.Dialog
import android.graphics.Color
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.alex.touchpad.R
import com.alex.touchpad.service.TouchpadAccessibilityService
import kotlinx.coroutines.launch

/**
 * Runs the existing cursor-centre calibration (AppContainer.calibrateCursorCenterMapping) behind the
 * same full-screen "do not touch" overlay the old UI used. Behaviour is unchanged: touch capture is
 * paused for the duration and restored afterwards.
 */
object CalibrationRunner {
    private const val TEXT_TAG = "calibration_overlay_text"
    private const val PROGRESS_TAG = "calibration_overlay_progress"
    private const val PROGRESS_MAX = 1000

    fun run(fragment: Fragment, onFinished: () -> Unit = {}) {
        val activity = fragment.requireActivity()
        val container = fragment.appContainer()
        activity.lifecycleScope.launch {
            val restoreCapture = container.overlayDesired.value || container.overlayAttached.value
            if (restoreCapture) {
                container.overlayDesired.value = false
                TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "calibration_start")
            }
            val overlay = createOverlay(activity, activity.getString(R.string.calibration_preparing), 0f)
            overlay.show()
            val result = runCatching {
                container.calibrateCursorCenterMapping { progress ->
                    activity.runOnUiThread { updateOverlay(overlay, progress.message, progress.progressFraction) }
                }
            }.getOrNull()
            overlay.dismiss()
            if (restoreCapture) {
                container.overlayDesired.value = true
                TouchpadAccessibilityService.instance?.requestManualReconcile(reason = "calibration_end")
            }
            val message = if (result != null) {
                activity.getString(
                    if (result.isLandscape) R.string.calibration_success_landscape else R.string.calibration_success_portrait,
                    result.unitsPerPxX,
                    result.unitsPerPxY,
                    result.maxErrorPx,
                )
            } else {
                activity.getString(R.string.calibrate_cursor_failed)
            }
            Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
            onFinished()
        }
    }

    private fun createOverlay(activity: android.app.Activity, message: String, fraction: Float): Dialog {
        val dialog = Dialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
        dialog.setCancelable(false)
        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.argb(190, 0, 0, 0))
            isClickable = true
            isFocusable = true
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        val text = TextView(activity).apply {
            tag = TEXT_TAG
            setTextColor(Color.WHITE)
            textSize = 22f
            gravity = Gravity.CENTER
            this.text = overlayText(activity, message, fraction)
        }
        val progress = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            tag = PROGRESS_TAG
            max = PROGRESS_MAX
            this.progress = (fraction.coerceIn(0f, 1f) * PROGRESS_MAX).toInt()
            isIndeterminate = false
        }
        content.addView(text, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        content.addView(
            progress,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = 24 },
        )
        root.addView(content, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        dialog.setContentView(root)
        return dialog
    }

    private fun updateOverlay(dialog: Dialog, message: String, fraction: Float) {
        val decor = dialog.window?.decorView ?: return
        val text = decor.findViewWithTag<TextView>(TEXT_TAG) ?: return
        text.text = overlayText(text.context, message, fraction)
        decor.findViewWithTag<ProgressBar>(PROGRESS_TAG)?.progress = (fraction.coerceIn(0f, 1f) * PROGRESS_MAX).toInt()
    }

    private fun overlayText(context: android.content.Context, message: String, fraction: Float): String {
        val percent = (fraction.coerceIn(0f, 1f) * 100f).toInt()
        return context.getString(R.string.calibration_overlay_text, message, percent)
    }
}
