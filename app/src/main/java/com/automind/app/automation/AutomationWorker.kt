package com.automind.app.automation

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.StatFs
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.automind.app.monitoring.MonitoringStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Periodic bounded maintenance observation; never changes system settings or deletes user data. */
class AutomationWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork() = withContext(Dispatchers.IO) {
        val prefs = applicationContext.getSharedPreferences("automind_automation", Context.MODE_PRIVATE)
        val store = MonitoringStore(applicationContext)
        if (!prefs.getBoolean("enabled", true)) {
            store.append("SCHEDULER", "Maintenance skipped: automation is disabled.")
            return@withContext Result.success()
        }
        val batteryManager = applicationContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val battery = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val threshold = prefs.getInt("battery_threshold", 20).coerceIn(5, 50)
        if (prefs.getBoolean("battery_rule", true) && battery in 0 until threshold) {
            store.append("SCHEDULER", "Maintenance deferred: battery is $battery%, below $threshold%.")
            return@withContext Result.success()
        }
        val connectivity = applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val capabilities = connectivity.activeNetwork?.let(connectivity::getNetworkCapabilities)
        val metered = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true
        if (prefs.getBoolean("metered_rule", true) && metered) {
            store.append("SCHEDULER", "Network-sensitive maintenance deferred on a metered or unavailable network.")
            return@withContext Result.success()
        }
        val storage = StatFs(applicationContext.filesDir.absolutePath)
        val freeMb = storage.availableBytes / (1024L * 1024L)
        store.append("SCHEDULER", "Scheduled health check completed. Battery=$battery%; app storage available=${freeMb}MB; metered=$metered.")
        Result.success()
    }
}
