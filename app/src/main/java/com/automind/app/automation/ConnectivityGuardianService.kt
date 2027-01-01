package com.automind.app.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.automind.app.MainActivity
import com.automind.app.R
import com.automind.app.monitoring.MonitoringStore
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * User-started foreground monitor. It observes Android's default network and
 * probes internet quality; it never attempts restricted radio toggles.
 */
class ConnectivityGuardianService : Service() {
    private lateinit var connectivity: ConnectivityManager
    private lateinit var store: MonitoringStore
    private val handler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val probing = AtomicBoolean(false)
    private var activeNetwork: Network? = null
    private var validated = false
    private var transport = "None"
    private var consecutiveFailures = 0
    private var slowSamples = 0
    private var recoveryQueued = false
    private var lastRecoveryQueuedAt = 0L

    private val probeRunnable = object : Runnable {
        override fun run() {
            probe()
            handler.postDelayed(this, PROBE_INTERVAL_MS)
        }
    }

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            activeNetwork = network
            publish("Network available; checking internet quality.")
        }
        override fun onLost(network: Network) {
            if (activeNetwork == network) activeNetwork = connectivity.activeNetwork
            validated = false
            consecutiveFailures++
            publish("Default network lost.")
            handler.postDelayed({ evaluateAutomaticRecovery("Default network lost.") }, LOSS_DEBOUNCE_MS)
        }
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            if (network != connectivity.activeNetwork) return
            activeNetwork = network
            validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            transport = when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                else -> "Other"
            }
            publish(if (validated) "Android reports validated internet." else "Network connected; internet not validated.")
            if (validated) {
                // A healthy connection starts a fresh outage window. Clear both
                // the in-flight latch and cooldown so a later outage can trigger
                // recovery immediately, even if it happens shortly after this one.
                recoveryQueued = false
                lastRecoveryQueuedAt = 0L
                consecutiveFailures = 0
                getSharedPreferences(ConnectivityPanelAssistantService.PREFS, Context.MODE_PRIVATE)
                    .edit().putBoolean(ConnectivityPanelAssistantService.KEY_PENDING, false).apply()
                probe()
            } else {
                handler.postDelayed({ evaluateAutomaticRecovery("Android reports no validated internet.") }, LOSS_DEBOUNCE_MS)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        connectivity = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        store = MonitoringStore(this)
        createNotificationChannel()
        startForeground(NOTIFICATION_ID, notification("Starting protection monitor…"))
        runCatching { connectivity.registerDefaultNetworkCallback(callback) }
            .onFailure { publish("Could not register network callback: ${it.message}") }
        activeNetwork = connectivity.activeNetwork
        // Immediately evaluate the initial state instead of waiting for a
        // network callback that may never arrive when startup is offline.
        handler.post {
            if (!hasValidatedInternet()) {
                evaluateAutomaticRecovery("Protection started while internet was unavailable.")
            }
        }
        handler.post(probeRunnable)
        publish(if (hasValidatedInternet()) "Foreground connectivity monitoring started; internet is available."
            else "Foreground connectivity monitoring started; internet is currently unavailable.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun evaluateAutomaticRecovery(reason: String) {
        val prefs = getSharedPreferences(ConnectivityPanelAssistantService.PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(ConnectivityPanelAssistantService.KEY_ENABLED, false) ||
            !prefs.getBoolean(ConnectivityPanelAssistantService.KEY_AUTO_BACKGROUND, false)) return
        if (hasValidatedInternet()) {
            recoveryQueued = false
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        // Do not leave the guardian permanently locked after one unsuccessful
        // attempt. Suppress duplicate triggers during the cooldown, then allow
        // another recovery attempt if internet is still unavailable.
        // A zero timestamp means no recovery has been attempted in this
        // service lifetime. Do not compare it to elapsedRealtime(): right
        // after boot that value can be below the cooldown and suppress the
        // very first recovery while the device is offline.
        if (lastRecoveryQueuedAt > 0L &&
            now - lastRecoveryQueuedAt < RECOVERY_COOLDOWN_MS) return
        recoveryQueued = false
        recoveryQueued = true
        lastRecoveryQueuedAt = now
        prefs.edit()
            .putBoolean(ConnectivityPanelAssistantService.KEY_PENDING, true)
            .putString(ConnectivityPanelAssistantService.KEY_STAGE, ConnectivityPanelAssistantService.STAGE_WIFI)
            .putString(ConnectivityPanelAssistantService.KEY_STATUS, "Internet loss detected in background. Automatically requesting the Android Internet panel.")
            .apply()
        store.append("AUTO RECOVERY", reason)
        sendBroadcast(Intent(ConnectivityPanelAssistantService.ACTION_AUTO_RECOVERY).setPackage(packageName))
        publish("Internet loss detected. Automatically triggering the opted-in connectivity panel recovery.")
    }

    private fun hasValidatedInternet(): Boolean {
        val network = connectivity.activeNetwork ?: return false
        val caps = connectivity.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun probe() {
        val network = activeNetwork ?: connectivity.activeNetwork
        if (network == null) {
            consecutiveFailures++
            publish("No active network available; internet unavailable. failures=$consecutiveFailures.", -1L, false)
            if (consecutiveFailures >= PROBE_FAILURE_THRESHOLD) {
                handler.post { evaluateAutomaticRecovery("No active network detected at startup or during monitoring.") }
            }
            return
        }
        if (!probing.compareAndSet(false, true)) return
        executor.execute {
            val started = System.nanoTime()
            val result = runCatching {
                val connection = network.openConnection(URL(PROBE_URL)) as HttpURLConnection
                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = PROBE_TIMEOUT_MS
                    connection.readTimeout = PROBE_TIMEOUT_MS
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.setRequestProperty("Cache-Control", "no-cache")
                    connection.responseCode
                } finally {
                    connection.disconnect()
                }
            }
            val latency = ((System.nanoTime() - started) / 1_000_000L).coerceAtLeast(0)
            if (result.getOrNull() == 204) {
                consecutiveFailures = 0
                // Successful probes confirm the previous outage has ended.
                // Reset cooldown here too because some networks do not deliver
                // a timely VALIDATED capability callback after recovery.
                recoveryQueued = false
                lastRecoveryQueuedAt = 0L
                if (latency >= SLOW_LATENCY_MS) slowSamples++ else slowSamples = 0
                val quality = if (slowSamples >= 3) "Unstable · repeated high latency" else "Reachable · ${latency}ms"
                publish("Internet probe succeeded: $quality", latency, true)
            } else {
                consecutiveFailures++
                slowSamples = 0
                val detail = result.fold({ "HTTP $it" }, { it.javaClass.simpleName })
                publish("Internet probe failed ($detail); failures=$consecutiveFailures.", latency, false)
                if (consecutiveFailures >= PROBE_FAILURE_THRESHOLD) {
                    handler.post { evaluateAutomaticRecovery("Internet probe failed $consecutiveFailures times.") }
                }
            }
            probing.set(false)
        }
    }

    private fun publish(message: String, latencyMs: Long = -1, probeOk: Boolean? = null) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit()
            .putString("status", message)
            .putString("transport", transport)
            .putBoolean("validated", validated)
            .putLong("latency_ms", latencyMs)
            .putBoolean("probe_ok", probeOk ?: false)
            .putInt("consecutive_failures", consecutiveFailures)
            .putBoolean("monitor_running", true)
            .apply()
        store.append("GUARDIAN", message)
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName))
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, notification(message))
    }

    private fun notification(message: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, ConnectivityGuardianService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("ThiefTether · Protection monitor")
            .setContentText(message.take(100))
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_media_pause, "Stop", stop)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            val channel = NotificationChannel(CHANNEL_ID, "ThiefTether network guardian", NotificationManager.IMPORTANCE_LOW)
            val recoveryChannel = NotificationChannel(RECOVERY_CHANNEL_ID, "ThiefTether recovery alerts", NotificationManager.IMPORTANCE_HIGH)
            manager.createNotificationChannel(channel)
            manager.createNotificationChannel(recoveryChannel)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        runCatching { connectivity.unregisterNetworkCallback(callback) }
        executor.shutdownNow()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("monitor_running", false)
            .putString("status", "Network guardian stopped.")
            .apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName))
        store.append("GUARDIAN", "Foreground connectivity monitoring stopped.")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val ACTION_STOP = "com.automind.app.action.STOP_GUARDIAN"
        const val ACTION_STATUS = "com.automind.app.action.GUARDIAN_STATUS"
        const val PREFS = "automind_guardian"
        private const val CHANNEL_ID = "automind_guardian"
        private const val NOTIFICATION_ID = 7201
        private const val RECOVERY_NOTIFICATION_ID = 7202
        private const val RECOVERY_CHANNEL_ID = "automind_recovery_alerts"
        private const val LOSS_DEBOUNCE_MS = 8_000L
        private const val RECOVERY_COOLDOWN_MS = 2 * 60_000L
        private const val PROBE_FAILURE_THRESHOLD = 2
        private const val PROBE_URL = "https://connectivitycheck.gstatic.com/generate_204"
        private const val PROBE_INTERVAL_MS = 15_000L
        private const val PROBE_TIMEOUT_MS = 4_000
        private const val SLOW_LATENCY_MS = 1_500L
    }
}
