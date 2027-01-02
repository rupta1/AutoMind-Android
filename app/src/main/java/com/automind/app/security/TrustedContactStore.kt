package com.ruhxmind.app.security

import android.content.Context

/**
 * Stores one user-designated emergency contact locally on this device.
 * No contacts permission, cloud upload, or background messaging is used.
 */
class TrustedContactStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "thieftether_trusted_contact",
        Context.MODE_PRIVATE
    )

    data class Contact(val name: String, val phone: String)

    fun get(): Contact? {
        val name = prefs.getString(KEY_NAME, null)?.trim().orEmpty()
        val phone = prefs.getString(KEY_PHONE, null)?.trim().orEmpty()
        return if (name.isNotBlank() && phone.isNotBlank()) Contact(name, phone) else null
    }

    fun save(name: String, phone: String): Boolean {
        val cleanName = name.trim().take(60)
        val cleanPhone = phone.trim().filter { it.isDigit() || it == '+' || it == ' ' || it == '-' || it == '(' || it == ')' }.take(24)
        val digits = cleanPhone.count { it.isDigit() }
        if (cleanName.isBlank() || digits < 7 || digits > 15) return false
        prefs.edit().putString(KEY_NAME, cleanName).putString(KEY_PHONE, cleanPhone).apply()
        return true
    }

    fun clear() {
        prefs.edit().remove(KEY_NAME).remove(KEY_PHONE).apply()
    }

    private companion object {
        const val KEY_NAME = "name"
        const val KEY_PHONE = "phone"
    }
}
