package com.automind.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.automind.app.automation.ConnectivityGuardianService
import com.automind.app.engine.AutomationEngine
import com.automind.app.engine.PolicyEngine
import com.automind.app.monitoring.MonitoringStore
import com.automind.app.network.NetworkMonitor
import java.text.DateFormat
import java.util.Date

class MainActivity : ComponentActivity() {
    private lateinit var monitor: NetworkMonitor
    private lateinit var store: MonitoringStore
    private lateinit var automation: AutomationEngine
    private var snapshot by mutableStateOf(NetworkMonitor.Snapshot(false, false, "Unknown", true))
    private var events by mutableStateOf(emptyList<MonitoringStore.Event>())
    private var guardianRunning by mutableStateOf(false)
    private var guardianStatus by mutableStateOf("Monitoring is stopped.")
    private var latency by mutableStateOf(-1L)
    private var failures by mutableIntStateOf(0)
    private var automationState by mutableStateOf(AutomationEngine.State(true, true, true, 20, -1, false, false, false, "Waiting for device signals.", false))

    private val guardianReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshGuardianState()
    }
    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            if (level >= 0) {
                automationState = automation.updateBattery(level * 100 / scale)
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
        refreshGuardianState()
        setContent {
            MaterialTheme {
                val advice = PolicyEngine.evaluate(snapshot)
                Scaffold { padding ->
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text("AutoMind", style = MaterialTheme.typography.headlineLarge)
                        Text("Standalone device intelligence · no ADB / Shizuku / root")

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("Connectivity", style = MaterialTheme.typography.titleMedium)
                                Text(snapshot.summary, style = MaterialTheme.typography.titleLarge)
                                Text("Transport: ${snapshot.transport} · Metered: ${snapshot.metered}")
                                Text("Android validated internet: ${snapshot.validatedInternet}")
                            }
                        }
                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Network guardian", style = MaterialTheme.typography.titleMedium)
                                Text(if (guardianRunning) "Foreground monitoring active" else "Foreground monitoring stopped")
                                Text(guardianStatus)
                                Text("HTTP reachability: ${if (latency >= 0) "${latency} ms" else "Not measured"}")
                                Text("Consecutive probe failures: $failures")
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { startGuardian() }, enabled = !guardianRunning) { Text("Start monitoring") }
                                    OutlinedButton(onClick = { stopGuardian() }, enabled = guardianRunning) { Text("Stop") }
                                }
                                OutlinedButton(onClick = { openConnectivityPanel() }, modifier = Modifier.fillMaxWidth()) {
                                    Text("Open Android internet controls")
                                }
                                Text(
                                    "Android does not allow normal apps to silently toggle Wi-Fi or mobile data. AutoMind monitors quality and opens system controls when radio changes need your approval.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Automation policies", style = MaterialTheme.typography.titleMedium)
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Column(Modifier.weight(1f)) {
                                        Text("Automation engine")
                                        Text("Control AutoMind-owned background work", style = MaterialTheme.typography.bodySmall)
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
                                        Text("Defer AutoMind network-sensitive jobs on metered connections", style = MaterialTheme.typography.bodySmall)
                                    }
                                    Switch(checked = automationState.pauseTransfersOnMetered, onCheckedChange = {
                                        automationState = automation.setMeteredRule(it)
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
                                Text("Battery: ${if (automationState.batteryPercent >= 0) "${automationState.batteryPercent}%" else "Waiting"}")
                                Text(automationState.lastDecision, style = MaterialTheme.typography.bodySmall)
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
                    }
                }
            }
        }
    }

    private fun startGuardian() {
        val intent = Intent(this, ConnectivityGuardianService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        guardianStatus = "Starting foreground monitor…"
        refreshGuardianState()
    }

    private fun stopGuardian() {
        stopService(Intent(this, ConnectivityGuardianService::class.java))
        refreshGuardianState()
    }

    private fun openConnectivityPanel() {
        val panel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
        runCatching { startActivity(Intent(panel)) }
            .onFailure { startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
    }

    private fun refreshGuardianState() {
        val prefs = getSharedPreferences(ConnectivityGuardianService.PREFS, Context.MODE_PRIVATE)
        guardianRunning = prefs.getBoolean("monitor_running", false)
        guardianStatus = prefs.getString("status", "Monitoring is stopped.") ?: "Monitoring is stopped."
        latency = prefs.getLong("latency_ms", -1L)
        failures = prefs.getInt("consecutive_failures", 0)
    }

    override fun onStart() {
        super.onStart()
        monitor.start(object : NetworkMonitor.Listener {
            override fun onNetworkChanged(snapshot: NetworkMonitor.Snapshot) {
                runOnUiThread {
                    if (this@MainActivity.snapshot != snapshot) {
                        this@MainActivity.snapshot = snapshot
                        automationState = automation.updateNetwork(snapshot.metered)
                        store.append("NETWORK", "${snapshot.summary}; ${snapshot.transport}; metered=${snapshot.metered}")
                        events = store.recent()
                    }
                }
            }
        })
        val guardianFilter = IntentFilter(ConnectivityGuardianService.ACTION_STATUS)
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(guardianReceiver, guardianFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(batteryReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(guardianReceiver, guardianFilter)
            registerReceiver(batteryReceiver, batteryFilter)
        }
        refreshGuardianState()
    }

    override fun onStop() {
        monitor.stop()
        runCatching { unregisterReceiver(guardianReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        super.onStop()
    }
}
