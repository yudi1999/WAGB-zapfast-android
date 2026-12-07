package com.zapfast.android.data

import android.content.Context
import java.security.MessageDigest

class PinLockManager(context: Context) {
    private val prefs = context.getSharedPreferences("zapfast_security", Context.MODE_PRIVATE)

    fun hasPin(): Boolean = prefs.getString("pin_hash", null) != null

    fun setPin(pin: String) {
        prefs.edit().putString("pin_hash", hashPin(pin)).apply()
    }

    fun clearPin() {
        prefs.edit().remove("pin_hash").apply()
    }

    fun verifyPin(pin: String): Boolean {
        val saved = prefs.getString("pin_hash", null) ?: return true
        return saved == hashPin(pin)
    }

    private fun hashPin(pin: String): String {
        val bytes = MessageDigest.getInstance("SHA-256")
            .digest("zapfast-salt:$pin".toByteArray())
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
