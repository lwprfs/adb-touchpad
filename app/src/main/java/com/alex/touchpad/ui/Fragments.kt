package com.alex.touchpad.ui

import androidx.fragment.app.Fragment
import com.alex.touchpad.TouchpadApplication
import com.alex.touchpad.core.AppContainer

internal fun Fragment.appContainer(): AppContainer =
    (requireActivity().application as TouchpadApplication).appContainer

internal fun Fragment.navigator(): AppNavigator? = activity as? AppNavigator
