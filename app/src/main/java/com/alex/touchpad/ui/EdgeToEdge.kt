package com.alex.touchpad.ui

import android.app.Activity
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Apps targeting Android 15+ are always edge-to-edge, so content has to keep clear of the system
 * bars, display cutout and keyboard itself.
 *
 * @param includeBottom false when a child (e.g. BottomNavigationView) already pads for the
 * navigation bar; the keyboard is still accounted for in that case.
 */
fun Activity.applySystemBarInsets(includeBottom: Boolean = true) {
    val content = findViewById<View>(android.R.id.content)
    ViewCompat.setOnApplyWindowInsetsListener(content) { view, insets ->
        val bars = insets.getInsets(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout(),
        )
        val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
        val bottom = if (includeBottom) {
            maxOf(bars.bottom, ime.bottom)
        } else {
            maxOf(0, ime.bottom - bars.bottom)
        }
        view.setPadding(bars.left, bars.top, bars.right, bottom)
        insets
    }
}
