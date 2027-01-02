package com.ruhxmind.app.security

import android.content.Context
import android.util.Patterns

/**
 * Stores the user-designated emergency email and event preferences locally.
 * No mail credentials or SMTP secrets are stored in the application.
 */
class EmergencyEmailStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    data class Config(
        val email: String,
        val simAlerts: Boolean,
        val connectivityAlerts: Boolean,
        val theftAlerts: Boolean,
        val includeLocation: Boolean
    )

    fun get(): Config? {
        val email = prefs.getString(KEY_EMAIL, null)?.trim().orEmpty()
        if (email.isBlank()) return null
        return Config(
            email = email,
            simAlerts = prefs.getBoolean(KEY_SIM, true),
            connectivityAlerts = prefs.getBoolean(KEY_CONNECTIVITY, true),
            theftAlerts = prefs.getBoolean(KEY_THEFT, true),
            includeLocation = prefs.getBoolean(KEY_LOCATION, true)
        )
    }

    fun save(email: String, sim: Boolean, connectivity: Boolean, theft: Boolean, location: Boolean): Boolean {
        val clean = email.trim().take(254)
        if (!Patterns.EMAIL_ADDRESS.matcher(clean).matches()) return false
        prefs.edit()
            .putString(KEY_EMAIL, clean)
            .putBoolean(KEY_SIM, sim)
            .putBoolean(KEY_CONNECTIVITY, connectivity)
            .putBoolean(KEY_THEFT, theft)
            .putBoolean(KEY_LOCATION, location)
            .apply()
        return true
    }

    fun clear() { prefs.edit().clear().apply() }

    companion object {
        private const val PREFS = "thieftether_emergency_email"
        private const val KEY_EMAIL = "email"
        private const val KEY_SIM = "sim_alerts"
        private const val KEY_CONNECTIVITY = "connectivity_alerts"
        private const val KEY_THEFT = "theft_alerts"
        private const val KEY_LOCATION = "include_location"
    }
}
