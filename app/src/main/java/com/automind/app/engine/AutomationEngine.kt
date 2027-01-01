package com.automind.app.engine

import android.content.Context

/** Local policy automation limited to AutoMind-owned workloads. */
class AutomationEngine(context: Context) {
    data class State(
        val enabled: Boolean, val pauseTransfersOnMetered: Boolean,
        val conserveWorkBelowBattery: Boolean, val batteryThreshold: Int,
        val batteryPercent: Int, val metered: Boolean,
        val backgroundTransfersPaused: Boolean, val maintenancePaused: Boolean,
        val lastDecision: String, val autoRestoreConnectivity: Boolean
    )
    private val prefs = context.applicationContext.getSharedPreferences("automind_automation", Context.MODE_PRIVATE)
    private var state = State(
        prefs.getBoolean("enabled", true), prefs.getBoolean("metered_rule", true),
        prefs.getBoolean("battery_rule", true), prefs.getInt("battery_threshold", 20).coerceIn(5, 50),
        -1, false, false, false, "Waiting for device signals.", prefs.getBoolean("auto_restore_connectivity", false)
    )
    @Synchronized fun current() = state
    @Synchronized fun setEnabled(v: Boolean): State {
        prefs.edit().putBoolean("enabled", v).apply()
        state = state.copy(enabled = v)
        return evaluate("Automation ${if (v) "enabled" else "disabled"}.")
    }
    @Synchronized fun setMeteredRule(v: Boolean): State {
        prefs.edit().putBoolean("metered_rule", v).apply()
        state = state.copy(pauseTransfersOnMetered = v)
        return evaluate("Metered-network rule updated.")
    }
    @Synchronized fun setBatteryRule(v: Boolean): State {
        prefs.edit().putBoolean("battery_rule", v).apply()
        state = state.copy(conserveWorkBelowBattery = v)
        return evaluate("Low-battery rule updated.")
    }
    @Synchronized fun setAutoRestoreConnectivity(v: Boolean): State {\n        prefs.edit().putBoolean("auto_restore_connectivity", v).apply()\n        state = state.copy(autoRestoreConnectivity = v)\n        return evaluate("Offline connectivity recovery ${if (v) "enabled" else "disabled"}.")\n    }\n    @Synchronized fun updateNetwork(v: Boolean): State { state = state.copy(metered = v); return evaluate("Network conditions evaluated.") }
    @Synchronized fun updateBattery(v: Int): State { state = state.copy(batteryPercent = v.coerceIn(0, 100)); return evaluate("Battery conditions evaluated.") }
    private fun evaluate(reason: String): State {
        val pauseTransfers = state.enabled && state.pauseTransfersOnMetered && state.metered
        val pauseMaintenance = state.enabled && state.conserveWorkBelowBattery &&
            state.batteryPercent >= 0 && state.batteryPercent < state.batteryThreshold
        val decisions = mutableListOf<String>()
        if (pauseTransfers != state.backgroundTransfersPaused) decisions += if (pauseTransfers)
            "Paused AutoMind-managed background transfers on metered network."
        else "Resumed AutoMind-managed background transfers."
        if (pauseMaintenance != state.maintenancePaused) decisions += if (pauseMaintenance)
            "Deferred nonessential AutoMind maintenance due to low battery."
        else "Resumed eligible AutoMind maintenance."
        state = state.copy(
            backgroundTransfersPaused = pauseTransfers,
            maintenancePaused = pauseMaintenance,
            lastDecision = decisions.joinToString(" ").ifBlank { reason }
        )
        return state
    }
}
