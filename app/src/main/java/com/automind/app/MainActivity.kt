package com.automind.app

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
import com.automind.app.engine.DeviceDiagnostics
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
    private lateinit var diagnostics: DeviceDiagnostics
    private lateinit var store: MonitoringStore
    private lateinit var shizukuController: ShizukuController
    private lateinit var userServiceController: ShizukuUserServiceController

    private var snapshot by mutableStateOf(NetworkMonitor.Snapshot(false, false, "Unknown", true))
    private var shizukuStatus by mutableStateOf(ShizukuStatus(false, false, "Unavailable"))
    private var shizukuMessage by mutableStateOf("Shizuku permission has not been requested.")
    private var userServiceMessage by mutableStateOf("Privileged UserService is stopped.")
    private var userServiceIdentity by mutableStateOf("Not connected")
    private var userServiceDiagnostics by mutableStateOf("No UserService diagnostics run yet.")
    private var output by mutableStateOf("No diagnostic run yet.")
    private var running by mutableStateOf(false)
    private var events by mutableStateOf(emptyList<MonitoringStore.Event>())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        monitor = NetworkMonitor(this)
        diagnostics = DeviceDiagnostics()
        store = MonitoringStore(this)
        events = store.recent()
        shizukuStatus = readShizukuStatus()
        shizukuController = ShizukuController(
            onStatusChanged = { shizukuStatus = it },
            onPermissionMessage = { shizukuMessage = it }
        )
        userServiceController = ShizukuUserServiceController(packageName) { message ->
            runOnUiThread { userServiceMessage = message }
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
                                Text(
                                    "The service runs with Shizuku's granted shell/root identity. It exposes only fixed read-only diagnostics.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        ElevatedCard {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Read-only network diagnostics", style = MaterialTheme.typography.titleMedium)
                                Button(enabled = !running, onClick = {
                                    running = true
                                    diagnostics.runNetworkDiagnostics { result -> runOnUiThread {
                                        output = "${if (result.success) "SUCCESS" else "FAILED"} · ${result.title}\n\n${result.output}"
                                        running = false
                                        store.append("DIAGNOSTIC", if (result.success) "Network diagnostics completed" else "Network diagnostics failed")
                                        events = store.recent()
                                    } }
                                }) { Text(if (running) "Running…" else "Run diagnostics") }
                                Text(output, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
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
                            "Automatic recovery remains disabled. Only explicitly requested, read-only diagnostics are available.",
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
        monitor.start(object : NetworkMonitor.Listener {
            override fun onNetworkChanged(snapshot: NetworkMonitor.Snapshot) {
                runOnUiThread {
                    if (this@MainActivity.snapshot != snapshot) {
                        this@MainActivity.snapshot = snapshot
                        store.append("NETWORK", "${snapshot.summary}; ${snapshot.transport}; metered=${snapshot.metered}")
                        events = store.recent()
                    }
                }
            }
        })
    }

    override fun onStop() {
        shizukuController.stop()
        monitor.stop()
        super.onStop()
    }

    override fun onDestroy() {
        diagnostics.close()
        userServiceController.close()
        super.onDestroy()
    }
}
