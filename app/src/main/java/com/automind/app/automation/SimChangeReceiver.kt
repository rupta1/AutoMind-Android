package com.automind.app.automation

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.content.ComponentName
import android.app.admin.DevicePolicyManager
import android.Manifest
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.app.NotificationCompat
import com.automind.app.monitoring.MonitoringStore

/**
 * Detects SIM presence/state transitions without reading phone numbers or SIM identifiers.
 * The first observed state is stored as a baseline to avoid a false startup alert.
 */
class SimChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false)) return
        val store = MonitoringStore(context)

        if (action == Intent.ACTION_AIRPLANE_MODE_CHANGED) {
            val enabled = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            val message = if (enabled) "Airplane mode enabled while SIM security monitoring was active. Cellular tracking and network access may be unavailable." else "Airplane mode disabled. Cellular radio availability is being restored by Android."
            store.append("SIM RADIO", message)
            showAlert(context, message)
            return
        }
        if (action != ACTION_SIM_STATE_CHANGED) return
        val state = intent.getStringExtra(EXTRA_SIM_STATE)?.uppercase() ?: return
        val slot = intent.getIntExtra(EXTRA_SLOT, 0).coerceAtLeast(0)
        val stateKey = "$KEY_SLOT_PREFIX$slot"
        val previous = prefs.getString(stateKey, null)

        if (previous == null || !prefs.getBoolean(KEY_INITIALIZED, false)) {
            prefs.edit().putString(stateKey, state).putBoolean(KEY_INITIALIZED, true).apply()
            store.append("SIM SECURITY", "SIM monitoring baseline established for slot $slot.")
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
            val airplaneMode = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
            val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
            val network = when {
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
                capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
                capabilities != null -> "Other"
                else -> "No active network"
            }
            val diagnostic = "$message Current network: $network. Airplane mode: ${if (airplaneMode) "on" else "off"}. " + captureLastKnownLocation(context)
            store.append("SIM ALERT", diagnostic)
            showAlert(context, diagnostic)
            if (prefs.getBoolean(KEY_AUTO_LOCK_ON_CHANGE, false)) {
                val policy = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                val admin = ComponentName(context, ThiefTetherDeviceAdminReceiver::class.java)
                if (policy.isAdminActive(admin)) {
                    runCatching { policy.lockNow() }
                        .onFailure { store.append("SIM SECURITY", "Automatic device lock failed: " + it.javaClass.simpleName) }
                } else {
                    store.append("SIM SECURITY", "Auto-lock is enabled, but Device Administrator permission is not active.")
                }
            }
        }
    }

    private fun captureLastKnownLocation(context: Context): String {
        val fine = context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val backgroundAllowed = Build.VERSION.SDK_INT < 29 || context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        if ((!fine && !coarse) || !backgroundAllowed) return "Location snapshot unavailable: location and background-location permission are required."
        return runCatching {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val location = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER).mapNotNull { provider ->
                runCatching { if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider) else null }.getOrNull()
            }.maxByOrNull { it.time }
            if (location == null) "No last-known location was available." else {
                val ageSeconds = (System.currentTimeMillis() - location.time).coerceAtLeast(0L) / 1000L
                "Last-known location: ${location.latitude}, ${location.longitude}; accuracy ${location.accuracy.toInt()} m; age ${ageSeconds} s."
            }
        }.getOrElse { "Location snapshot failed: ${it.javaClass.simpleName}." }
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
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setAutoCancel(true)
                .build()
        )
    }

    companion object {
        const val PREFS = "thieftether_sim_security"
        const val KEY_ENABLED = "enabled"
        const val KEY_INITIALIZED = "initialized"
        const val KEY_AUTO_LOCK_ON_CHANGE = "auto_lock_on_sim_change"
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
