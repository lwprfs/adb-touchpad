package com.alex.touchpad.ui.settings

import android.content.Context
import androidx.annotation.StringRes
import com.alex.touchpad.R
import java.math.BigDecimal

data class NumberRule(
    val integer: Boolean,
    val min: Double? = null,
    val minInclusive: Boolean = true,
    val max: Double? = null,
    val unit: String = "",
)

sealed interface NumberResult {
    data class Ok(val value: Double) : NumberResult
    data class Invalid(@StringRes val message: Int, val args: List<Any> = emptyList()) : NumberResult
}

object SettingsValidation {

    fun validate(raw: String?, rule: NumberRule): NumberResult {
        val text = raw?.trim()?.replace(',', '.').orEmpty()
        if (text.isEmpty()) {
            return NumberResult.Invalid(R.string.setting_error_empty)
        }
        val value = text.toDoubleOrNull()
        if (value == null || value.isNaN() || value.isInfinite()) {
            return NumberResult.Invalid(R.string.setting_error_not_number)
        }
        if (rule.integer && (text.contains('.') || value != Math.rint(value) || value > Int.MAX_VALUE || value < Int.MIN_VALUE)) {
            return NumberResult.Invalid(R.string.setting_error_not_integer)
        }
        if (!rule.integer && Math.abs(value) > Float.MAX_VALUE) {
            return NumberResult.Invalid(R.string.setting_error_not_number)
        }
        val min = rule.min
        val max = rule.max
        if (min != null && max != null && (value < min || value > max)) {
            return NumberResult.Invalid(R.string.setting_error_range, listOf(format(min), format(max)))
        }
        if (min != null) {
            if (rule.minInclusive && value < min) {
                return NumberResult.Invalid(R.string.setting_error_min, listOf(format(min)))
            }
            if (!rule.minInclusive && value <= min) {
                return NumberResult.Invalid(R.string.setting_error_min_exclusive, listOf(format(min)))
            }
        }
        if (max != null && value > max) {
            return NumberResult.Invalid(R.string.setting_error_max, listOf(format(max)))
        }
        return NumberResult.Ok(value)
    }

    fun helperText(context: Context, rule: NumberRule): String {
        val unit = if (rule.unit.isBlank()) "" else " ${rule.unit}"
        val min = rule.min
        val max = rule.max
        return when {
            min != null && max != null -> context.getString(R.string.setting_helper_range, format(min), format(max)) + unit
            min != null && rule.minInclusive -> context.getString(R.string.setting_helper_min, format(min)) + unit
            min != null -> context.getString(R.string.setting_helper_min_exclusive, format(min)) + unit
            max != null -> context.getString(R.string.setting_helper_max, format(max)) + unit
            else -> unit.trim()
        }
    }

    fun format(value: Double): String = format(value as Number)

    fun format(value: Number): String {
        val decimal = when (value) {
            is Float -> BigDecimal(value.toString())
            is Double -> BigDecimal(value.toString())
            else -> BigDecimal(value.toString())
        }
        val stripped = decimal.stripTrailingZeros()
        return if (stripped.scale() < 0) stripped.setScale(0).toPlainString() else stripped.toPlainString()
    }

    fun parseBoolean(raw: String): Boolean? = when (raw.trim().lowercase()) {
        "true", "1", "yes", "on" -> true
        "false", "0", "no", "off" -> false
        else -> null
    }

    fun parseIntInRange(raw: String, min: Int, max: Int = Int.MAX_VALUE): Int? =
        raw.trim().toIntOrNull()?.takeIf { it in min..max }

    fun parseFloatWithRule(raw: String, rule: NumberRule): Float? =
        (validate(raw, rule) as? NumberResult.Ok)?.value?.toFloat()
}
