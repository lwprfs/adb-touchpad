package com.alex.touchpad.ui

import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.MotionEvent
import android.view.ViewGroup
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.concurrent.atomic.AtomicReference

class TouchOrientationProbeActivity : ComponentActivity() {

    data class TapSample(
        val rawX: Float,
        val rawY: Float,
        val localX: Float,
        val localY: Float,
    )

    private val latestTap = AtomicReference<TapSample?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = intent.getIntExtra(
            EXTRA_REQUESTED_ORIENTATION,
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
        )
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                    latestTap.set(
                        TapSample(
                            rawX = event.rawX,
                            rawY = event.rawY,
                            localX = event.x,
                            localY = event.y,
                        ),
                    )
                }
                true
            }
            requestFocus()
        }
        setContentView(root)
        hideSystemUi()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            hideSystemUi()
        }
    }

    fun consumeLatestTap(): TapSample? = latestTap.getAndSet(null)

    fun clearLatestTap() {
        latestTap.set(null)
    }

    private fun hideSystemUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    companion object {
        const val EXTRA_REQUESTED_ORIENTATION = "requested_orientation"
    }
}
