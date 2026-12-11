package com.alex.touchpad.ui.setup

import androidx.annotation.StringRes
import com.alex.touchpad.R

/** Input validation for the wireless-debugging pairing form. */
object SetupValidation {
    const val PAIRING_CODE_LENGTH = 6
    const val MIN_PORT = 1
    const val MAX_PORT = 65535

    data class PairingValidation(
        val port: Int,
        val code: String,
        @StringRes val portError: Int?,
        @StringRes val codeError: Int?,
    )

    fun validatePairing(portText: String?, codeText: String?): PairingValidation {
        val portRaw = portText?.trim().orEmpty()
        val codeRaw = codeText?.trim().orEmpty()
        val port = portRaw.toIntOrNull()
        val portError = when {
            portRaw.isEmpty() -> R.string.setup_error_port_empty
            port == null || port !in MIN_PORT..MAX_PORT -> R.string.setup_error_port_range
            else -> null
        }
        val codeError = when {
            codeRaw.isEmpty() -> R.string.setup_error_code_empty
            codeRaw.length != PAIRING_CODE_LENGTH || !codeRaw.all { it.isDigit() } -> R.string.setup_error_code_format
            else -> null
        }
        return PairingValidation(port ?: 0, codeRaw, portError, codeError)
    }
}
