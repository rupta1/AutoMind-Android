package com.automind.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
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
    private var userServiceDiagnostics by mutableStateOf("No UserService diagnostics run yet.")
    private var recoveryStatus by mutableStateOf("Recovery is idle.")
    private val recoveryHandler = Handler(Looper.getMainLooper())
    private var recoveryInProgress = false
    private var lastRecoveryAttemptAt = 0L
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
            runOnUiThread {
                userServiceMessage = message
                if (message == "Privileged service connected." && automationState.autoRestoreConnectivity) evaluateConnectivityRecovery()
            }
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
                                Text("Automatic recovery uses Wi-Fi first, then mobile data if Wi-Fi has no validated internet.", style = MaterialTheme.typography.bodySmall)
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
                                        Text("Wi-Fi-first automatic connectivity")
                                        Text("Enable Wi-Fi first; enable mobile data if Wi-Fi has no validated internet after 20 seconds.", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.autoRestoreConnectivity, onCheckedChange = {
                                        automationState = automation.setAutoRestoreConnectivity(it)
                                        recoveryStatus = if (it) "Starting Wi-Fi-first automatic recovery…" else "Automatic connectivity recovery paused."
                                        store.append("AUTOMATION", automationState.lastDecision)
                                        events = store.recent()
                                        if (it) {
                                            if (shizukuStatus.available && shizukuStatus.authorized) userServiceController.bind()
                                            else recoveryStatus = "Enable Shizuku and authorize AutoMind once to allow automatic radio control."
                                        } else {
                                            recoveryInProgress = false
                                            recoveryHandler.removeCallbacksAndMessages(null)
                                        }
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
                                Text(userServiceDiagnostics, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                                Text("Recovery: $recoveryStatus", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    "Requires Shizuku authorization. AutoMind uses fixed allow-listed actions to enable Wi-Fi and mobile data; it does not run arbitrary shell commands.",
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
        if (automationState.autoRestoreConnectivity && shizukuStatus.available && shizukuStatus.authorized) {
            userServiceController.bind()
        }
        monitor.start(object : NetworkMonitor.Listener {
            override fun onNetworkChanged(snapshot: NetworkMonitor.Snapshot) {
                runOnUiThread {
                    if (this@MainActivity.snapshot != snapshot) {
                        this@MainActivity.snapshot = snapshot
                        automationState = automation.updateNetwork(snapshot.metered)
                        if (automationState.autoRestoreConnectivity) evaluateConnectivityRecovery()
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

    private fun evaluateConnectivityRecovery() {
        if (!automationState.enabled || !automationState.autoRestoreConnectivity) return
        if (snapshot.validatedInternet && snapshot.transport == "Wi-Fi") {
            recoveryInProgress = false
            recoveryHandler.removeCallbacksAndMessages(null)
            recoveryStatus = "Wi-Fi has validated internet. Wi-Fi-first mode active."
            return
        }
        if (recoveryInProgress) return
        if (!shizukuStatus.available || !shizukuStatus.authorized) {
            recoveryStatus = "Waiting for Shizuku authorization; automatic radio control is unavailable."
            return
        }
        if (!userServiceController.isConnected()) {
            recoveryStatus = "Connecting to the privileged recovery service…"
            userServiceController.bind()
            return
        }
        startWifiFirstRecovery()
    }

    private fun startWifiFirstRecovery() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastRecoveryAttemptAt < 5 * 60_000L || recoveryInProgress) return
        lastRecoveryAttemptAt = now
        recoveryInProgress = true
        recoveryStatus = "Step 1/2: enabling Wi-Fi and checking for validated internet…"
        store.append("RECOVERY", "Wi-Fi-first recovery started.")
        events = store.recent()
        userServiceController.executeAction("enable_wifi") { result ->
            runOnUiThread {
                store.append("RECOVERY", "Wi-Fi enable request: $result")
                events = store.recent()
                recoveryHandler.postDelayed({
                    if (!automationState.autoRestoreConnectivity || !automationState.enabled) {
                        recoveryInProgress = false
                        return@postDelayed
                    }
                    if (snapshot.validatedInternet && snapshot.transport == "Wi-Fi") {
                        recoveryStatus = "Wi-Fi recovered. Mobile-data fallback was not requested."
                        recoveryInProgress = false
                        store.append("RECOVERY", recoveryStatus)
                        events = store.recent()
                    } else {
                        recoveryStatus = "Step 2/2: Wi-Fi did not obtain validated internet; enabling mobile data…"
                        userServiceController.executeAction("enable_mobile_data") { mobileResult ->
                            runOnUiThread {
                                recoveryStatus = "Mobile-data fallback requested. Waiting for Android to select a validated network…"
                                store.append("RECOVERY", "Mobile-data enable request: $mobileResult")
                                events = store.recent()
                                recoveryHandler.postDelayed({
                                    recoveryInProgress = false
                                    recoveryStatus = if (snapshot.validatedInternet) {
                                        "Internet available through ${snapshot.transport}. Android selected the active network."
                                    } else {
                                        "Wi-Fi and mobile data were requested, but Android still reports no validated internet."
                                    }
                                    store.append("RECOVERY", recoveryStatus)
                                    events = store.recent()
                                }, 10_000L)
                            }
                        }
                    }
                }, 20_000L)
            }
        }
    }

    override fun onDestroy() {
        recoveryHandler.removeCallbacksAndMessages(null)
        userServiceController.close()
        super.onDestroy()
    }
}
