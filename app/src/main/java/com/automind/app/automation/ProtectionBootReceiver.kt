package com.automind.app.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.automind.app.monitoring.MonitoringStore

/**
 * Restores the user-enabled foreground protection monitor after reboot or
 * app replacement. It never enables protection if the user opted out.
 */
class ProtectionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED) return

        val prefs = context.getSharedPreferences(
            ConnectivityPanelAssistantService.PREFS,
            Context.MODE_PRIVATE
        )
        val enabled = prefs.getBoolean(ConnectivityPanelAssistantService.KEY_ENABLED, false)
        val automatic = prefs.getBoolean(ConnectivityPanelAssistantService.KEY_AUTO_BACKGROUND, false)
        if (enabled && automatic) {
            MonitoringStore(context).append(
                "BOOT",
                "Device startup detected. Restoring previously enabled ThiefTether protection."
            )
            val service = Intent(context, ConnectivityGuardianService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(service)
                } else {
                    context.startService(service)
                }
            }.onFailure {
                MonitoringStore(context).append(
                    "BOOT",
                    "Automatic protection restore was blocked by Android: ${it.javaClass.simpleName}. Open ThiefTether to resume protection."
                )
            }
        }

        val theftPrefs = context.getSharedPreferences(TheftGuardService.PREFS, Context.MODE_PRIVATE)
        if (theftPrefs.getBoolean(TheftGuardService.KEY_ARMED, false)) {
            runCatching {
                val theftIntent = Intent(context, TheftGuardService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(theftIntent)
                } else {
                    context.startService(theftIntent)
                }
            }.onFailure {
                MonitoringStore(context).append(
                    "BOOT",
                    "Theft Guard could not be restored automatically: ${it.javaClass.simpleName}."
                )
            }
        }
    }
}
