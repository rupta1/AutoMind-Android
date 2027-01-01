package com.automind.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.automind.app.engine.AutomationEngine
import com.automind.app.engine.PolicyEngine
import com.automind.app.monitoring.MonitoringStore
import com.automind.app.network.NetworkMonitor
import com.automind.app.shizuku.ShizukuController
import com.automind.app.shizuku.ShizukuStatus
import com.automind.app.shizuku.ShizukuUserServiceController
import com.automind.app.shizuku.readShizukuStatus
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private lateinit var monitor: NetworkMonitor
    private lateinit var store: MonitoringStore
    private lateinit var automation: AutomationEngine
    private lateinit var shizukuController: ShizukuController
    private lateinit var userServiceController: ShizukuUserServiceController

    private var snapshot by mutableStateOf(NetworkMonitor.Snapshot(false, false, "Unknown", true))
    private var shizukuStatus by mutableStateOf(ShizukuStatus(false, false, "Unavailable"))
    private var shizukuMessage by mutableStateOf("Shizuku permission has not been requested.")
    private var userServiceMessage by mutableStateOf("Privileged UserService is stopped.")
    private var userServiceIdentity by mutableStateOf("Not connected")
    private var userServiceDiagnostics by mutableStateOf("No UserService diagnostics run yet.")\n    private var recoveryStatus by mutableStateOf("Recovery is idle.")
    private var events by mutableStateOf(emptyList<MonitoringStore.Event>())
    private var automationState by mutableStateOf(AutomationEngine.State(true, true, true, 20, -1, false, false, false, "Waiting for device signals.", false))

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (level >= 0) {
                automationState = automation.updateBattery(level * 100 / scale)
                store.append("AUTOMATION", automationState.lastDecision)
                events = store.recent()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        monitor = NetworkMonitor(this)
        store = MonitoringStore(this)
        automation = AutomationEngine(this)
        automationState = automation.current()
        events = store.recent()
        shizukuStatus = readShizukuStatus()
        shizukuController = ShizukuController(
            onStatusChanged = { shizukuStatus = it },
            onPermissionMessage = { shizukuMessage = it }
        )
        userServiceController = ShizukuUserServiceController(packageName) { message ->
            runOnUiThread {\n                userServiceMessage = message\n                if (message == "Privileged service connected." && automationState.autoRestoreConnectivity) attemptOfflineRecovery()\n            }
        }

        setContent {
            MaterialTheme {
                val advice = PolicyEngine.evaluate(snapshot)
                Scaffold { padding ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("AutoMind", style = MaterialTheme.typography.headlineLarge)
                        Text("Device intelligence · monitoring mode")

                        ElevatedCard {
                            Column(Modifier.padding(16.dp)) {
                                Text("Connectivity", style = MaterialTheme.typography.titleMedium)
                                Text(snapshot.summary, style = MaterialTheme.typography.titleLarge)
                                Text("Transport: ${snapshot.transport}")
                                Text("Metered: ${snapshot.metered}")
                                Text("Validated internet: ${snapshot.validatedInternet}")
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp)) {
                                Text("Policy assessment", style = MaterialTheme.typography.titleMedium)
                                Text(advice.level)
                                Text(advice.headline)
                                Text(advice.detail)
                                Text("Advisory only · no settings changed", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Autonomous automation", style = MaterialTheme.typography.titleMedium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Automation engine")
                                        Text(if (automationState.enabled) "Running local policies" else "Paused", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.enabled, onCheckedChange = {
                                        automationState = automation.setEnabled(it)
                                        store.append("AUTOMATION", automationState.lastDecision)
                                        events = store.recent()
                                    })
                                }
                                HorizontalDivider()
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Metered network protection")
                                        Text("Pause AutoMind-managed transfers on metered networks", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.pauseTransfersOnMetered, onCheckedChange = {
                                        automationState = automation.setMeteredRule(it)
                                        store.append("AUTOMATION", automationState.lastDecision)
                                        events = store.recent()
                                    })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Offline connectivity recovery")
                                        Text("When offline, request Wi-Fi and mobile data activation through Shizuku", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.autoRestoreConnectivity, onCheckedChange = {
                                        automationState = automation.setAutoRestoreConnectivity(it)
                                        store.append("AUTOMATION", automationState.lastDecision)
                                        events = store.recent()
                                    })
                                }
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Low-battery conservation")
                                        Text("Defer nonessential AutoMind maintenance below ${automationState.batteryThreshold}%", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.conserveWorkBelowBattery, onCheckedChange = {
                                        automationState = automation.setBatteryRule(it)
                                        store.append("AUTOMATION", automationState.lastDecision)
                                        events = store.recent()
                                    })
                                }
                                Text("Battery: ${if (automationState.batteryPercent >= 0) "${automationState.batteryPercent}%" else "Waiting"} · Network metered: ${automationState.metered}")
                                Text("Background transfers: ${if (automationState.backgroundTransfersPaused) "Paused" else "Allowed"}")
                                Text("Maintenance: ${if (automationState.maintenancePaused) "Deferred" else "Eligible"}")
                                Text(automationState.lastDecision, style = MaterialTheme.typography.bodySmall)
                                Text("Policies currently control AutoMind-owned workloads, not Android-wide settings.", style = MaterialTheme.typography.bodySmall)
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Shizuku connection", style = MaterialTheme.typography.titleMedium)
                                Text(shizukuStatus.label)
                                Text("Privilege: ${shizukuStatus.privilege}")
                                Text(shizukuMessage, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        enabled = shizukuStatus.available && !shizukuStatus.authorized,
                                        onClick = { shizukuController.requestPermission() }
                                    ) { Text("Request permission") }
                                    OutlinedButton(onClick = { shizukuStatus = readShizukuStatus() }) {
                                        Text("Refresh")
                                    }
                                }
                                Text(
                                    "Permission is requested through Shizuku's own confirmation UI. AutoMind does not grant itself access.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Privileged UserService", style = MaterialTheme.typography.titleMedium)
                                Text(userServiceMessage)
                                Text(userServiceIdentity, style = MaterialTheme.typography.bodySmall)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        enabled = shizukuStatus.available && shizukuStatus.authorized,
                                        onClick = { userServiceController.bind() }
                                    ) { Text("Start service") }
                                    OutlinedButton(onClick = { userServiceController.inspectIdentity { result ->
                                        runOnUiThread { userServiceIdentity = result }
                                    } }) { Text("Check identity") }
                                    TextButton(onClick = { userServiceController.unbind(); userServiceIdentity = "Not connected" }) {
                                        Text("Stop")
                                    }
                                }
                                OutlinedButton(
                                    enabled = shizukuStatus.available && shizukuStatus.authorized,
                                    onClick = { userServiceController.runAllDiagnostics { result ->
                                        runOnUiThread { userServiceDiagnostics = result }
                                    } }
                                ) { Text("Run UserService diagnostics") }
                                Text(userServiceDiagnostics, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)\n                                Text("Recovery: $recoveryStatus", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "The service runs with Shizuku's granted shell/root identity. It exposes only fixed read-only diagnostics.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Local event history", style = MaterialTheme.typography.titleMedium)
                                    TextButton(onClick = { store.clear(); events = emptyList() }) { Text("Clear") }
                                }
                                if (events.isEmpty()) Text("No events recorded.")
                                events.forEach { event ->
                                    Text("${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(event.timestamp))} · ${event.category}")
                                    Text(event.message, style = MaterialTheme.typography.bodySmall)
                                    HorizontalDivider()
                                }
                                Text("Stored locally · maximum 100 events", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                        Text(
                            "Local automation policies run automatically for AutoMind-managed workloads. Android-wide settings and other apps remain untouched.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        shizukuController.start()
        registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        monitor.start(object : NetworkMonitor.Listener {
            override fun onNetworkChanged(snapshot: NetworkMonitor.Snapshot) {
                runOnUiThread {
                    if (this@MainActivity.snapshot != snapshot) {
                        this@MainActivity.snapshot = snapshot
                        automationState = automation.updateNetwork(snapshot.metered)
                        if ((!snapshot.connected || !snapshot.validatedInternet) && automationState.autoRestoreConnectivity) attemptOfflineRecovery()
                        store.append("NETWORK", "${snapshot.summary}; ${snapshot.transport}; metered=${snapshot.metered}")
                        store.append("AUTOMATION", automationState.lastDecision)
                        events = store.recent()
                    }
                }
            }
        })
    }

    override fun onStop() {
        shizukuController.stop()
        monitor.stop()
        runCatching { unregisterReceiver(batteryReceiver) }
        super.onStop()
    }

    private var lastRecoveryAttemptAt = 0L

    private fun attemptOfflineRecovery() {
        if (!automationState.autoRestoreConnectivity || !automationState.enabled) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRecoveryAttemptAt < 60_000L) return
        lastRecoveryAttemptAt = now
        if (!shizukuStatus.available || !shizukuStatus.authorized) {
            recoveryStatus = "Blocked: Shizuku unavailable or permission missing."\n            store.append("RECOVERY", recoveryStatus)
            events = store.recent()
            return
        }
        if (!userServiceController.isConnected()) {
            userServiceController.bind()
            return
        }
        userServiceController.inspectRadioState { radio ->
            runOnUiThread {
                val wifiDisabled = radio.contains("WIFI_STATE_BEGIN") &&
                    (radio.contains("Wi-Fi is disabled", true) || radio.contains("Wi-Fi disabled", true) ||
                     radio.contains("Wi-Fi is not enabled", true))
                val mobileDisabled = radio.contains("MOBILE_DATA_STATE_BEGIN") &&
                    radio.substringAfter("MOBILE_DATA_STATE_BEGIN").substringBefore("MOBILE_DATA_STATE_END").trim() == "0"
                recoveryStatus = "Radio states inspected; applying only confirmed disabled-radio actions."\n                store.append("RECOVERY", "Radio state before recovery: ${radio.take(900)}")
                if (wifiDisabled) userServiceController.executeAction("enable_wifi") { result ->
                    runOnUiThread { recoveryStatus = "Wi-Fi request returned; awaiting state verification."; store.append("RECOVERY", "Wi-Fi enable result: $result"); events = store.recent() }
                }
                if (mobileDisabled) userServiceController.executeAction("enable_mobile_data") { result ->
                    runOnUiThread { recoveryStatus = "Mobile-data request returned; awaiting state verification."; store.append("RECOVERY", "Mobile-data enable result: $result"); events = store.recent() }
                }
                if (!wifiDisabled && !mobileDisabled) {
                    recoveryStatus = "No confirmed disabled radio; no action sent."\n                    store.append("RECOVERY", recoveryStatus)
                    events = store.recent()
                }
                window.decorView.postDelayed({
                    userServiceController.inspectRadioState { after ->
                        runOnUiThread {
                            val wifiEnabled = after.contains("Wi-Fi is enabled", true) || after.contains("Wi-Fi enabled", true)\n                            val mobileEnabled = after.substringAfter("MOBILE_DATA_STATE_BEGIN").substringBefore("MOBILE_DATA_STATE_END").trim() == "1"\n                            recoveryStatus = "Radio check: Wi-Fi ${if (wifiEnabled) "enabled" else "unknown/off"}; mobile data ${if (mobileEnabled) "enabled" else "unknown/off"}. Internet: ${if (snapshot.validatedInternet) "verified" else "not yet validated"}."\n                            store.append("RECOVERY", "Radio state after recovery request: ${after.take(900)}")
                            events = store.recent()
                        }
                    }
                }, 8_000L)
            }
        }
    }

    override fun onDestroy() {
        userServiceController.close()
        super.onDestroy()
    }
}
