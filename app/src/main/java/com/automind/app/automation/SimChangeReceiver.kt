package com.automind.app.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.automind.app.monitoring.MonitoringStore

/**
 * Detects SIM presence/state transitions without reading phone numbers or SIM identifiers.
 * The first observed state is stored as a baseline to avoid a false startup alert.
 */
class SimChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != ACTION_SIM_STATE_CHANGED) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return

        val state = intent.getStringExtra(EXTRA_SIM_STATE)?.uppercase() ?: return
        val slot = intent.getIntExtra(EXTRA_SLOT, 0).coerceAtLeast(0)
        val stateKey = "$KEY_SLOT_PREFIX$slot"
        val previous = prefs.getString(stateKey, null)

        if (previous == null || !prefs.getBoolean(KEY_INITIALIZED, false)) {
            prefs.edit().putString(stateKey, state).putBoolean(KEY_INITIALIZED, true).apply()
            MonitoringStore(context).append("SIM SECURITY", "SIM monitoring baseline established for slot $slot.")
            return
        }

        if (previous == state) return
        prefs.edit().putString(stateKey, state).apply()

        val presenceChanged = (previous == STATE_READY || previous == STATE_LOADED) &&
            (state == STATE_ABSENT || state == STATE_NOT_READY) ||
            (previous == STATE_ABSENT && (state == STATE_READY || state == STATE_LOADED))

        if (presenceChanged) {
            val message = if (state == STATE_ABSENT || state == STATE_NOT_READY) {
                "SIM removal or loss detected in slot $slot."
            } else {
                "A SIM was detected in slot $slot. Verify that this change was authorized."
            }
            MonitoringStore(context).append("SIM ALERT", message)
            showAlert(context, message)
        }
    }

    private fun showAlert(context: Context, message: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "SIM security alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Alerts when SIM presence changes."
                }
            )
        }
        manager.notify(
            NOTIFICATION_ID,
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_lock_lock)
                .setContentTitle("ThiefTether · SIM security alert")
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_SECURITY)
                .setAutoCancel(true)
                .build()
        )
    }

    companion object {
        const val PREFS = "thieftether_sim_security"
        const val KEY_ENABLED = "enabled"
        const val KEY_INITIALIZED = "initialized"
        private const val KEY_SLOT_PREFIX = "slot_state_"
        private const val ACTION_SIM_STATE_CHANGED = "android.intent.action.SIM_STATE_CHANGED"
        private const val EXTRA_SIM_STATE = "ss"
        private const val EXTRA_SLOT = "phone"
        private const val STATE_READY = "READY"
        private const val STATE_LOADED = "LOADED"
        private const val STATE_ABSENT = "ABSENT"
        private const val STATE_NOT_READY = "NOT_READY"
        private const val CHANNEL_ID = "thieftether_sim_security_alerts"
        private const val NOTIFICATION_ID = 7310
    }
}
