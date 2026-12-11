package com.alex.touchpad.service

import android.content.Context
import android.content.SharedPreferences

/** User choices for the floating touchpad: button order, hidden buttons and auto-vanish. */
object NavLayout {
    private const val ORDER = "order"
    private const val HIDDEN = "hidden"
    private const val VANISH = "vanish"

    fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences("touchpad_layout", Context.MODE_PRIVATE)

    /** All actions of a category in the user's order (new actions go last). */
    fun ordered(context: Context, category: NavCategory): List<NavAction> {
        val saved = prefs(context).getString(ORDER, "").orEmpty().split(',')
        return NavAction.forCategory(category).sortedBy { saved.indexOf(it.name).let { i -> if (i < 0) Int.MAX_VALUE else i } }
    }

    fun isShown(context: Context, action: NavAction): Boolean =
        action.name !in prefs(context).getStringSet(HIDDEN, emptySet()).orEmpty()

    fun setShown(context: Context, action: NavAction, shown: Boolean) {
        val hidden = prefs(context).getStringSet(HIDDEN, emptySet()).orEmpty().toMutableSet()
        if (shown) hidden.remove(action.name) else hidden.add(action.name)
        prefs(context).edit().putStringSet(HIDDEN, hidden).apply()
    }

    fun move(context: Context, action: NavAction, offset: Int) {
        val all = NavCategory.values().flatMap { ordered(context, it) }.toMutableList()
        val from = all.indexOf(action)
        val to = from + offset
        if (to !in all.indices || all[to].category != action.category) return
        all[from] = all[to].also { all[to] = action }
        prefs(context).edit().putString(ORDER, all.joinToString(",") { it.name }).apply()
    }

    fun vanishEnabled(context: Context): Boolean = prefs(context).getBoolean(VANISH, true)

    fun setVanishEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(VANISH, enabled).apply()
    }
}
