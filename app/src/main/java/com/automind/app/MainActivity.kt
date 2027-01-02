package com.ruhxmind.app

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.location.LocationManager
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.app.admin.DevicePolicyManager
import com.ruhxmind.app.automation.ThiefTetherDeviceAdminReceiver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.ContactEmergency
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.IconButton
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ruhxmind.app.automation.ConnectivityGuardianService
import com.ruhxmind.app.automation.ConnectivityPanelAssistantService
import com.ruhxmind.app.automation.TheftGuardService
import com.ruhxmind.app.automation.SimChangeReceiver
import com.ruhxmind.app.engine.AutomationEngine
import com.ruhxmind.app.monitoring.MonitoringStore
import com.ruhxmind.app.network.NetworkMonitor
import com.ruhxmind.app.security.TrustedContactStore
import com.ruhxmind.app.security.EmergencyEmailStore
import java.text.DateFormat
import java.util.Date

private val Night = Color(0xFF080D18)
private val Panel = Color(0xFF121B2B)
private val PanelRaised = Color(0xFF182438)
private val Accent = Color(0xFF54D6C5)
private val Blue = Color(0xFF6D9EFF)
private val Muted = Color(0xFF9BAAC0)
private val Good = Color(0xFF54D6A0)
private val Warning = Color(0xFFFFC36B)

class MainActivity : ComponentActivity() {
    private lateinit var monitor: NetworkMonitor
    private lateinit var store: MonitoringStore
    private lateinit var automation: AutomationEngine
    private lateinit var trustedContacts: TrustedContactStore
    private lateinit var emergencyEmailStore: EmergencyEmailStore
    private var emergencyEmail by mutableStateOf("")
    private var emailSimAlerts by mutableStateOf(true)
    private var emailConnectivityAlerts by mutableStateOf(true)
    private var emailTheftAlerts by mutableStateOf(true)
    private var emailIncludeLocation by mutableStateOf(true)
    private var emergencyEmailSaved by mutableStateOf(false)
    private var contactName by mutableStateOf("")
    private var contactPhone by mutableStateOf("")
    private var contactSaved by mutableStateOf(false)
    private var theftGuardArmed by mutableStateOf(false)
    private var simMonitoringEnabled by mutableStateOf(false)
    private var activeModule by mutableStateOf<SecurityModule?>(null)
    private var snapshot by mutableStateOf(NetworkMonitor.Snapshot(false, false, "Unknown", true))
    private var events by mutableStateOf(emptyList<MonitoringStore.Event>())
    private var guardianRunning by mutableStateOf(false)
    private var guardianStatus by mutableStateOf("Monitoring is stopped.")
    private var latency by mutableStateOf(-1L)
    private var failures by mutableIntStateOf(0)
    private var panelAssistantEnabled by mutableStateOf(false)
    private var autoBackgroundRecovery by mutableStateOf(false)
    private var batteryOptimizationExempt by mutableStateOf(false)
    private var panelAccessibilityGranted by mutableStateOf(false)
    private var panelAssistantStatus by mutableStateOf("Not configured.")
    private var automationState by mutableStateOf(AutomationEngine.State(true, true, true, 20, -1, false, false, false, "Waiting for device signals.", false))

    private val guardianReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshGuardianState()
    }
    private val panelAssistantReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = refreshPanelAssistantState()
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
        trustedContacts = TrustedContactStore(this)
        emergencyEmailStore = EmergencyEmailStore(this)
        emergencyEmailStore.get()?.let { config ->
            emergencyEmail = config.email
            emailSimAlerts = config.simAlerts
            emailConnectivityAlerts = config.connectivityAlerts
            emailTheftAlerts = config.theftAlerts
            emailIncludeLocation = config.includeLocation
            emergencyEmailSaved = true
        }
        trustedContacts.get()?.let { contactName = it.name; contactPhone = it.phone; contactSaved = true }
        theftGuardArmed = getSharedPreferences(TheftGuardService.PREFS, Context.MODE_PRIVATE).getBoolean(TheftGuardService.KEY_ARMED, false)
        simMonitoringEnabled = getSharedPreferences(SimChangeReceiver.PREFS, Context.MODE_PRIVATE).getBoolean(SimChangeReceiver.KEY_ENABLED, false)
        automationState = automation.current()
        events = store.recent()
        refreshGuardianState()
        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Accent,
                    secondary = Blue,
                    background = Night,
                    surface = Panel,
                    surfaceVariant = PanelRaised,
                    onPrimary = Night,
                    onBackground = Color(0xFFF3F6FC),
                    onSurface = Color(0xFFF3F6FC),
                    onSurfaceVariant = Muted
                )
            ) {
                SecurityDashboard()
            }
        }
    }

    @Composable
    private fun SecurityDashboard() {
        val online = snapshot.validatedInternet
        val protectionOn = guardianRunning && panelAssistantEnabled && autoBackgroundRecovery
        Scaffold(
            containerColor = Night,
            bottomBar = {
                NavigationBar(containerColor = Panel, contentColor = Accent) {
                    NavigationBarItem(selected = true, onClick = {}, icon = { Icon(Icons.Outlined.Home, contentDescription = "Home") }, label = { Text("Home") })
                    NavigationBarItem(selected = false, onClick = { store.append("NAVIGATION", "Protection settings are shown on Home."); events = store.recent() }, icon = { Icon(Icons.Outlined.Security, contentDescription = "Protection") }, label = { Text("Protection") })
                    NavigationBarItem(selected = false, onClick = { store.append("NAVIGATION", "Event history is available below on Home."); events = store.recent() }, icon = { Icon(Icons.Outlined.History, contentDescription = "Activity") }, label = { Text("Activity") })
                }
            }
        ) { padding ->
            Column(
                Modifier.fillMaxSize().background(Night).verticalScroll(rememberScrollState())
                    .padding(padding).padding(horizontal = 18.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (activeModule == SecurityModule.ACCOUNT) {\n                    AccountPage(onBack = { activeModule = null })\n                } else if (activeModule == SecurityModule.FIND_DEVICE) {
                    FindDevicePage(onBack = { activeModule = null })
                } else if (activeModule == SecurityModule.SIM) {
                    SimSecurityPage(onBack = { activeModule = null })
                } else if (activeModule == SecurityModule.THEFT_ALARM) {
                    TheftAlarmPage(onBack = { activeModule = null })
                } else {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("THIEFTETHER", color = Accent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Text("Device protection", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                    Surface(shape = CircleShape, color = PanelRaised) {
                        Icon(Icons.Outlined.Shield, contentDescription = "ThiefTether shield", modifier = Modifier.padding(12.dp).size(30.dp), tint = Accent)
                    }
                }
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(26.dp)) {
                    Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = if (protectionOn) Good.copy(alpha = .15f) else Warning.copy(alpha = .15f), shape = RoundedCornerShape(50)) {
                                Text(if (protectionOn) "  PROTECTION ACTIVE  " else "  SETUP REQUIRED  ", modifier = Modifier.padding(vertical = 7.dp), color = if (protectionOn) Good else Warning, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.weight(1f))
                            Text("● LIVE", color = if (guardianRunning) Good else Muted, style = MaterialTheme.typography.labelSmall)
                        }
                        Text(if (protectionOn) "Your device is being monitored" else "Activate your protection", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                        Text("Internet-off protection watches connectivity and starts recovery when an outage is detected.", color = Muted, style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(if (online) "Internet connected" else "Internet unavailable", color = if (online) Good else Warning, fontWeight = FontWeight.SemiBold)
                                Text("Network: ${snapshot.transport}", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Button(
                                onClick = { if (guardianRunning) stopGuardian() else startGuardian() },
                                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = Night),
                                shape = RoundedCornerShape(14.dp)
                            ) { Text(if (guardianRunning) "Stop monitor" else "Start protection", fontWeight = FontWeight.Bold) }
                        }
                        HorizontalDivider(color = Muted.copy(alpha = .18f))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Metric("Latency", if (latency >= 0) "${latency} ms" else "—")
                            Metric("Failed probes", failures.toString())
                            Metric("Guardian", if (guardianRunning) "Running" else "Stopped")
                        }
                    }
                }
                SectionHeading("CORE PROTECTION", "Your first line of defence")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(color = Accent.copy(alpha = .13f), shape = RoundedCornerShape(13.dp)) {
                                Icon(Icons.Outlined.WifiOff, contentDescription = "Internet-Off Protection", modifier = Modifier.padding(12.dp).size(28.dp), tint = Accent)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Internet-Off Protection", fontWeight = FontWeight.SemiBold)
                                Text("Automatic connectivity recovery", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            Text(if (autoBackgroundRecovery) "ON" else "OFF", color = if (autoBackgroundRecovery) Good else Warning, fontWeight = FontWeight.Bold)
                        }
                        SettingSwitch("Panel assistant", "Allows the opted-in accessibility helper to handle supported system controls.", panelAssistantEnabled) { enabled ->
                            panelAssistantEnabled = enabled
                            getSharedPreferences(ConnectivityPanelAssistantService.PREFS, Context.MODE_PRIVATE).edit()
                                .putBoolean(ConnectivityPanelAssistantService.KEY_ENABLED, enabled)
                                .putBoolean(ConnectivityPanelAssistantService.KEY_PENDING, false).apply()
                            panelAssistantStatus = if (enabled) "Panel assistant enabled. Accessibility access is required." else "Panel assistant disabled."
                            store.append("PANEL ASSISTANT", panelAssistantStatus); events = store.recent()
                        }
                        SettingSwitch("Automatic background recovery", "Detect outages and trigger recovery without tapping a notification.", autoBackgroundRecovery) { enabled ->
                            autoBackgroundRecovery = enabled
                            getSharedPreferences(ConnectivityPanelAssistantService.PREFS, Context.MODE_PRIVATE)
                                .edit().putBoolean(ConnectivityPanelAssistantService.KEY_AUTO_BACKGROUND, enabled).apply()
                            if (enabled) startGuardian()
                            store.append("AUTO RECOVERY", if (enabled) "Automatic background recovery enabled." else "Automatic background recovery disabled.")
                            events = store.recent()
                        }
                        Text(panelAssistantStatus, color = Muted, style = MaterialTheme.typography.bodySmall)
                        Button(
                            onClick = { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(containerColor = PanelRaised, contentColor = Color.White),
                            shape = RoundedCornerShape(13.dp)
                        ) { Text(if (panelAccessibilityGranted) "Accessibility settings · enabled" else "Enable accessibility service") }
                        OutlinedButton(
                            onClick = {
                                val pm = getSystemService(POWER_SERVICE) as PowerManager
                                if (!pm.isIgnoringBatteryOptimizations(packageName)) {
                                    runCatching { startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(android.net.Uri.parse("package:$packageName"))) }
                                        .onFailure { startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                                }
                                refreshPanelAssistantState()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(13.dp)
                        ) { Text(if (batteryOptimizationExempt) "Background allowance · granted" else "Allow background operation") }
                        Text("Accessibility: ${if (panelAccessibilityGranted) "Enabled" else "Required"}  •  Battery exemption: ${if (batteryOptimizationExempt) "Granted" else "Not granted"}", color = Muted, style = MaterialTheme.typography.labelSmall)
                        Text("Android may restrict system-panel interaction while locked. Monitoring remains provided by the foreground guardian.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SectionHeading("SECURITY MODULES", "Planned protection layers")\n                FeatureCard(Icons.Outlined.Lock, "RuhXmind account", "Sign in & register device", Modifier.fillMaxWidth(), onClick = { activeModule = SecurityModule.ACCOUNT })
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureCard(Icons.Outlined.LocationOn, "Find device", "Location & last seen", Modifier.weight(1f), onClick = { activeModule = SecurityModule.FIND_DEVICE })
                    FeatureCard(Icons.Outlined.NotificationsActive, "Theft alarm", if (theftGuardArmed) "Armed · tap for settings" else "Motion & unplug alerts", Modifier.weight(1f), onClick = { activeModule = SecurityModule.THEFT_ALARM })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FeatureCard(Icons.Outlined.SimCard, "SIM security", if (simMonitoringEnabled) "Monitoring enabled" else "Tap to configure alerts", Modifier.weight(1f), onClick = { activeModule = SecurityModule.SIM })
                    FeatureCard(Icons.Outlined.Lock, "Remote actions", "Lock & lost mode", Modifier.weight(1f))
                }
                SectionHeading("EMERGENCY CONTACT", "A trusted person to notify")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.ContactEmergency, contentDescription = "Emergency contact", tint = Accent, modifier = Modifier.size(26.dp))
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Trusted contact", fontWeight = FontWeight.SemiBold)
                                Text("Saved only on this device", color = Muted, style = MaterialTheme.typography.bodySmall)
                            }
                            if (contactSaved) Text("SAVED", color = Good, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                        OutlinedTextField(
                            value = contactName,
                            onValueChange = { contactName = it; contactSaved = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Contact name") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                        OutlinedTextField(
                            value = contactPhone,
                            onValueChange = { contactPhone = it; contactSaved = false },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Phone number with country code") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            onClick = {
                                if (trustedContacts.save(contactName, contactPhone)) {
                                    contactSaved = true
                                    store.append("CONTACT", "Trusted emergency contact saved on this device.")
                                    events = store.recent()
                                } else {
                                    contactSaved = false
                                    guardianStatus = "Enter a contact name and a valid phone number (7–15 digits)."
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text("Save trusted contact") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    trustedContacts.clear()
                                    contactName = ""
                                    contactPhone = ""
                                    contactSaved = false
                                    store.append("CONTACT", "Trusted emergency contact removed.")
                                    events = store.recent()
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) { Text("Remove") }
                            OutlinedButton(
                                onClick = {
                                    val saved = trustedContacts.get()
                                    if (saved != null) {
                                        val message = "ThiefTether security update: ${saved.name}, this is a user-initiated device security status message. Internet status: ${if (snapshot.validatedInternet) "available" else "unavailable"}. Protection: ${if (guardianRunning) "running" else "stopped"}. Please contact the device owner."
                                        val sms = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(saved.phone)}"))
                                            .putExtra("sms_body", message)
                                        runCatching { startActivity(sms) }
                                    }
                                },
                                enabled = contactSaved,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Icon(Icons.Outlined.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Share status")
                            }
                        }
                        Text("ThiefTether does not send messages automatically. Sharing opens your SMS app for your review and confirmation.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }

                SectionHeading("EMERGENCY EMAIL", "Trusted email for security incident reports")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Emergency email recipient", fontWeight = FontWeight.SemiBold)
                        Text(if (emergencyEmailSaved) "Saved on this device" else "Not configured", color = Muted, style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = emergencyEmail, onValueChange = { emergencyEmail = it; emergencyEmailSaved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Emergency email address") }, singleLine = true, shape = RoundedCornerShape(12.dp))
                        Text("Notify for these event types", fontWeight = FontWeight.SemiBold)
                        SettingSwitch("SIM tampering", "SIM removal, loss or reinsertion.", emailSimAlerts) { emailSimAlerts = it; emergencyEmailSaved = false }
                        SettingSwitch("Connectivity loss", "Internet protection outage/recovery incidents.", emailConnectivityAlerts) { emailConnectivityAlerts = it; emergencyEmailSaved = false }
                        SettingSwitch("Theft alarm", "Movement or charger-disconnection alarm events.", emailTheftAlerts) { emailTheftAlerts = it; emergencyEmailSaved = false }
                        SettingSwitch("Include available location", "Include last-known coordinates when present in event records.", emailIncludeLocation) { emailIncludeLocation = it; emergencyEmailSaved = false }
                        Button(onClick = {
                            emergencyEmailSaved = emergencyEmailStore.save(emergencyEmail, emailSimAlerts, emailConnectivityAlerts, emailTheftAlerts, emailIncludeLocation)
                            store.append("EMERGENCY EMAIL", if (emergencyEmailSaved) "Emergency email recipient and alert preferences saved." else "Invalid emergency email address; settings were not saved.")
                            events = store.recent()
                        }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Save emergency email") }
                        OutlinedButton(onClick = {
                            val config = emergencyEmailStore.get()
                            if (config != null) {
                                val selected = store.recent(100).filter { event ->
                                    (config.simAlerts && event.category.contains("SIM", true)) ||
                                    (config.connectivityAlerts && (event.category.contains("NETWORK", true) || event.category.contains("GUARDIAN", true) || event.category.contains("AUTO RECOVERY", true))) ||
                                    (config.theftAlerts && event.category.contains("THEFT", true))
                                }
                                val report = buildString {
                                    appendLine("ThiefTether emergency security report")
                                    appendLine("Device time: " + DateFormat.getDateTimeInstance().format(Date()))
                                    appendLine("Internet: " + (if (snapshot.validatedInternet) "available" else "unavailable"))
                                    appendLine("Network: " + snapshot.transport)
                                    appendLine()
                                    if (selected.isEmpty()) appendLine("No matching security events are currently recorded.")
                                    selected.take(30).forEach { event ->
                                        appendLine(DateFormat.getDateTimeInstance().format(Date(event.timestamp)) + " | " + event.category)
                                        appendLine(event.message)
                                        appendLine()
                                    }
                                    if (!config.includeLocation) appendLine("Location details omitted by user preference.")
                                    appendLine("Review this report before sending.")
                                }
                                val emailIntent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + Uri.encode(config.email)))
                                    .putExtra(Intent.EXTRA_SUBJECT, "ThiefTether emergency security alert")
                                    .putExtra(Intent.EXTRA_TEXT, report)
                                runCatching { startActivity(emailIntent) }.onFailure { guardianStatus = "No compatible email app is available." }
                            }
                        }, enabled = emergencyEmailSaved, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Prepare emergency email report") }
                        Text("This opens your email app and requires review and sending. Automatic background delivery requires a secure authenticated backend. Location is included only when present in recorded events.", color = Muted, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { emergencyEmailStore.clear(); emergencyEmail = ""; emergencyEmailSaved = false }) { Text("Remove emergency email") }
                    }
                }
                SectionHeading("DEVICE HEALTH", "Background readiness")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        HealthRow("Foreground guardian", if (guardianRunning) "Running" else "Stopped", guardianRunning)
                        HealthRow("Accessibility service", if (panelAccessibilityGranted) "Enabled" else "Needs setup", panelAccessibilityGranted)
                        HealthRow("Battery exemption", if (batteryOptimizationExempt) "Granted" else "Recommended", batteryOptimizationExempt)
                        HealthRow("Internet", if (online) "Validated" else "Not validated", online)
                        Text(guardianStatus, color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                }
                SectionHeading("RECENT ACTIVITY", "On-device event history")
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(20.dp)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Security timeline", fontWeight = FontWeight.SemiBold)
                            TextButton(onClick = { store.clear(); events = emptyList() }) { Text("Clear") }
                        }
                        if (events.isEmpty()) Text("No activity recorded yet.", color = Muted)
                        events.take(8).forEach { event ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("${event.category}  ·  ${DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(event.timestamp))}", color = Accent, style = MaterialTheme.typography.labelSmall)
                                Text(event.message, color = Color(0xFFD5DDEC), style = MaterialTheme.typography.bodySmall)
                            }
                            HorizontalDivider(color = Muted.copy(alpha = .15f))
                        }
                        Text("Stored locally · maximum 100 events", color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
                Text("THIEFTETHER  •  YOUR PHONE. ALWAYS PROTECTED.", color = Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.align(Alignment.CenterHorizontally))
                Spacer(Modifier.height(8.dp))
                }
            }
        }
    }

    @Composable
    private fun ModulePageHeader(title: String, subtitle: String, onBack: () -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, contentDescription = "Back", tint = Accent) }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    @Composable
    private fun FindDevicePage(onBack: () -> Unit) {
        var locationText by remember { mutableStateOf("No location snapshot captured yet.") }
        var status by remember { mutableStateOf("Location permission is required to capture a snapshot.") }
        var loading by remember { mutableStateOf(false) }
        val locationPermissions = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions()
        ) { grants ->
            val allowed = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
            if (allowed) {
                loading = true
                locationText = readLastKnownLocationSnapshot()
                status = if (locationText.startsWith("Location unavailable")) "No usable location fix was available." else "Last-known location retrieved."
                loading = false
            } else {
                status = "Location permission was denied. You can grant it later in Android app settings."
            }
        }
        ModulePageHeader("Find device", "On-device location and last-seen snapshot", onBack)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Outlined.LocationOn, contentDescription = null, tint = Accent, modifier = Modifier.size(34.dp))
                Text("Location snapshot", fontWeight = FontWeight.SemiBold)
                Text(locationText, color = Color(0xFFD5DDEC), style = MaterialTheme.typography.bodyMedium)
                Text(status, color = Muted, style = MaterialTheme.typography.bodySmall)
                if (loading) CircularProgressIndicator(color = Accent)
                Button(
                    onClick = {
                        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                        if (fine || coarse) {
                            loading = true
                            locationText = readLastKnownLocationSnapshot()
                            status = if (locationText.startsWith("Location unavailable")) "No usable location fix was available." else "Last-known location retrieved."
                            loading = false
                        } else {
                            locationPermissions.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Capture location snapshot") }
                OutlinedButton(
                    onClick = { runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) } },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) { Text("Location permission settings") }
            }
        }
        Text("This first Find Device phase captures the last location Android already knows. It does not continuously track the device, guarantee a fresh GPS fix, or upload coordinates. A future secure backend is needed for remote location retrieval.", color = Muted, style = MaterialTheme.typography.bodySmall)
    }

    private fun readLastKnownLocationSnapshot(): String {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return "Location unavailable: permission not granted."
        return runCatching {
            val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val best = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
                .mapNotNull { provider ->
                    runCatching { if (manager.isProviderEnabled(provider)) manager.getLastKnownLocation(provider) else null }.getOrNull()
                }.maxByOrNull { it.time }
            if (best == null) "Location unavailable: Android has no last-known GPS or network fix."
            else {
                val age = (System.currentTimeMillis() - best.time).coerceAtLeast(0L) / 1000L
                val saved = "Last known: ${best.latitude}, ${best.longitude}; accuracy ±${best.accuracy.toInt()} m; age ${age}s."
                store.append("FIND DEVICE", saved)
                events = store.recent()
                saved
            }
        }.getOrElse { "Location unavailable: ${it.javaClass.simpleName}." }
    }

    @Composable
    private fun SimSecurityPage(onBack: () -> Unit) {
        var loading by remember { mutableStateOf(true) }
        var loadError by remember { mutableStateOf<String?>(null) }
        var simEvents by remember { mutableStateOf(emptyList<MonitoringStore.Event>()) }
        LaunchedEffect(Unit) {
            try {
                simEvents = store.recent().filter { it.category.contains("SIM", ignoreCase = true) }
            } catch (error: Exception) {
                loadError = error.message ?: "Unable to load SIM security activity."
            } finally { loading = false }
        }
        ModulePageHeader("SIM security", "SIM removal and reinsertion monitoring", onBack)
        if (loading) {
            Box(Modifier.fillMaxWidth().padding(36.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Accent) }
        } else if (loadError != null) {
            ModuleMessageCard("Unable to load SIM security", loadError ?: "Unknown error", "Retry") {
                loading = true; loadError = null
                simEvents = runCatching { store.recent().filter { it.category.contains("SIM", true) } }
                    .onFailure { loadError = it.message ?: "Unable to load SIM activity." }.getOrDefault(emptyList())
                loading = false
            }
        } else {
            Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.SimCard, contentDescription = null, tint = Accent, modifier = Modifier.size(30.dp))
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("SIM change monitoring", fontWeight = FontWeight.SemiBold)
                            Text(if (simMonitoringEnabled) "Monitoring enabled" else "Monitoring disabled", color = Muted, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(if (simMonitoringEnabled) "ON" else "OFF", color = if (simMonitoringEnabled) Good else Warning, fontWeight = FontWeight.Bold)
                    }
                    SettingSwitch("Enable SIM monitoring", "Detect SIM removal or insertion and record a local security alert. No phone number or SIM identifier is collected.", simMonitoringEnabled) { enabled ->
                        simMonitoringEnabled = enabled
                        getSharedPreferences(SimChangeReceiver.PREFS, Context.MODE_PRIVATE).edit()
                            .putBoolean(SimChangeReceiver.KEY_ENABLED, enabled)
                            .putBoolean(SimChangeReceiver.KEY_INITIALIZED, false).apply()
                        store.append("SIM SECURITY", if (enabled) "SIM change monitoring enabled. The next observed state becomes the baseline." else "SIM change monitoring disabled.")
                        simEvents = store.recent().filter { it.category.contains("SIM", true) }
                    }
                    Text("The first observed SIM state establishes a baseline. Broadcast delivery depends on Android and device firmware.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = Muted.copy(alpha = .18f))
                    Text("Automatic device lock", fontWeight = FontWeight.SemiBold)
                    Text("Lock the phone after a SIM change. Android requires explicit Device Administrator activation.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    SettingSwitch("Lock device on SIM change", "Requires active Device Administrator permission.", getSharedPreferences(SimChangeReceiver.PREFS, Context.MODE_PRIVATE).getBoolean(SimChangeReceiver.KEY_AUTO_LOCK_ON_CHANGE, false)) { enabled ->
                        getSharedPreferences(SimChangeReceiver.PREFS, Context.MODE_PRIVATE).edit().putBoolean(SimChangeReceiver.KEY_AUTO_LOCK_ON_CHANGE, enabled).apply()
                        if (enabled) {
                            val adminIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, ComponentName(this@MainActivity, ThiefTetherDeviceAdminReceiver::class.java))
                                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Allow ThiefTether to lock this phone after a detected SIM change.")
                            runCatching { startActivity(adminIntent) }.onFailure { loadError = "Could not open administrator activation." }
                        } else {
                            val policy = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                            val admin = ComponentName(this@MainActivity, ThiefTetherDeviceAdminReceiver::class.java)
                            if (policy.isAdminActive(admin)) runCatching { policy.removeActiveAdmin(admin) }
                        }
                    }
                    OutlinedButton(onClick = {
                        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED && checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION), 4301)
                        else if (Build.VERSION.SDK_INT >= 29 && checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 4302)
                        else { store.append("SIM SECURITY", "Location permission is ready for last-known snapshots."); simEvents = store.recent().filter { it.category.contains("SIM", true) } }
                    }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) { Text("Enable location snapshots") }
                    Text("Last-known coordinates are recorded locally only. Background location may require a separate Android permission step. No coordinates are uploaded.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    HorizontalDivider(color = Muted.copy(alpha = .18f))
                    Text("SIM PIN protection", fontWeight = FontWeight.SemiBold)
                    Text("A SIM PIN can help prevent a removed physical SIM from being used in another phone. ThiefTether cannot enable or change the SIM PIN itself.", color = Muted, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(
                        onClick = {
                            runCatching { startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                                .onFailure { loadError = "Could not open Android security settings." }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("Open Android security settings") }
                    Text("Look for SIM card lock controls in Android settings. Keep your SIM PIN safe; repeated incorrect attempts can require your carrier's PUK code.", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            SectionHeading("SIM ACTIVITY", "Local SIM security events")
            if (simEvents.isEmpty()) {
                ModuleMessageCard("No SIM events yet", "SIM removal or reinsertion events will appear here after monitoring observes a state change.", null, {})
            } else {
                simEvents.take(20).forEach { event ->
                    Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${event.category} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(event.timestamp))}", color = Accent, style = MaterialTheme.typography.labelSmall)
                            Text(event.message, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TheftAlarmPage(onBack: () -> Unit) {
        var actionError by remember { mutableStateOf<String?>(null) }
        ModulePageHeader("Theft alarm", "Movement and charger-disconnection detection", onBack)
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(22.dp)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = Accent, modifier = Modifier.size(30.dp))
                    Column(Modifier.weight(1f).padding(start = 12.dp)) {
                        Text("Theft Guard", fontWeight = FontWeight.SemiBold)
                        Text(if (theftGuardArmed) "Active in background" else "Currently disarmed", color = Muted, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(if (theftGuardArmed) "ARMED" else "OFF", color = if (theftGuardArmed) Good else Warning, fontWeight = FontWeight.Bold)
                }
                SettingSwitch("Arm Theft Guard", "Trigger a local sound and vibration alarm when unexpected movement or charger removal is detected.", theftGuardArmed) { enabled ->
                    val prefs = getSharedPreferences(TheftGuardService.PREFS, Context.MODE_PRIVATE)
                    try {
                        if (enabled) {
                            prefs.edit().putBoolean(TheftGuardService.KEY_ARMED, true).apply()
                            val service = Intent(this@MainActivity, TheftGuardService::class.java)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service) else startService(service)
                            theftGuardArmed = true
                            actionError = null
                            store.append("THEFT GUARD", "Theft Guard armed by the user.")
                        } else {
                            prefs.edit().putBoolean(TheftGuardService.KEY_ARMED, false).apply()
                            stopService(Intent(this@MainActivity, TheftGuardService::class.java))
                            theftGuardArmed = false
                            actionError = null
                            store.append("THEFT GUARD", "Theft Guard disarmed by the user.")
                        }
                        events = store.recent()
                    } catch (error: Exception) {
                        prefs.edit().putBoolean(TheftGuardService.KEY_ARMED, !enabled).apply()
                        theftGuardArmed = !enabled
                        actionError = error.message ?: "Could not update Theft Guard."
                    }
                }
                Text("Place the phone on a stable surface before arming. A 5-second grace period is provided. Disarm before picking it up. Motion sensitivity may vary by device.", color = Muted, style = MaterialTheme.typography.bodySmall)
                if (actionError != null) Text(actionError ?: "", color = Warning, style = MaterialTheme.typography.bodySmall)
            }
        }
        SectionHeading("RECENT THEFT ACTIVITY", "Movement and charger alerts")
        val theftEvents = events.filter { it.category.contains("THEFT", true) }
        if (theftEvents.isEmpty()) {
            ModuleMessageCard("No theft alerts recorded", "When the alarm detects movement or charger disconnection, the event will appear here.", null, {})
        } else {
            theftEvents.take(20).forEach { event ->
                Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${event.category} · ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(event.timestamp))}", color = Accent, style = MaterialTheme.typography.labelSmall)
                        Text(event.message, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }

    @Composable
    private fun ModuleMessageCard(title: String, message: String, action: String?, onAction: () -> Unit) {
        Card(colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold)
                Text(message, color = Muted, style = MaterialTheme.typography.bodySmall)
                if (action != null) OutlinedButton(onClick = onAction) { Text(action) }
            }
        }
    }

    private fun startGuardian() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 4201)
            guardianStatus = "Allow notifications, then start protection again."
            return
        }
        val intent = Intent(this, ConnectivityGuardianService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        guardianStatus = "Starting foreground protection…"
        refreshGuardianState()
    }

    private fun stopGuardian() {
        stopService(Intent(this, ConnectivityGuardianService::class.java))
        refreshGuardianState()
    }

    private fun refreshGuardianState() {
        val prefs = getSharedPreferences(ConnectivityGuardianService.PREFS, Context.MODE_PRIVATE)
        guardianRunning = prefs.getBoolean("monitor_running", false)
        guardianStatus = prefs.getString("status", "Monitoring is stopped.") ?: "Monitoring is stopped."
        latency = prefs.getLong("latency_ms", -1L)
        failures = prefs.getInt("consecutive_failures", 0)

        // Refresh from Android's live ConnectivityManager state whenever the
        // foreground service broadcasts an update. This avoids showing a
        // stale dashboard snapshot after an outage or recovery.
        runCatching {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val caps = cm.activeNetwork?.let(cm::getNetworkCapabilities)
            val transport = when {
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
                caps != null -> "Other"
                else -> "None"
            }
            snapshot = NetworkMonitor.Snapshot(
                connected = caps != null,
                validatedInternet = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
                transport = transport,
                metered = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true
            )
        }
        events = store.recent()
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
        val panelFilter = IntentFilter(ConnectivityPanelAssistantService.ACTION_STATUS)
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(guardianReceiver, guardianFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(panelAssistantReceiver, panelFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(batteryReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(guardianReceiver, guardianFilter)
            registerReceiver(panelAssistantReceiver, panelFilter)
            registerReceiver(batteryReceiver, batteryFilter)
        }
        refreshGuardianState()
        refreshPanelAssistantState()
    }

    override fun onResume() {
        super.onResume()
        refreshGuardianState()
        refreshPanelAssistantState()
    }

    private fun refreshPanelAssistantState() {
        val prefs = getSharedPreferences(ConnectivityPanelAssistantService.PREFS, Context.MODE_PRIVATE)
        panelAssistantEnabled = prefs.getBoolean(ConnectivityPanelAssistantService.KEY_ENABLED, false)
        autoBackgroundRecovery = prefs.getBoolean(ConnectivityPanelAssistantService.KEY_AUTO_BACKGROUND, false)
        panelAssistantStatus = prefs.getString(ConnectivityPanelAssistantService.KEY_STATUS, "Not configured.") ?: "Not configured."
        val power = getSystemService(POWER_SERVICE) as PowerManager
        batteryOptimizationExempt = power.isIgnoringBatteryOptimizations(packageName)
        val enabled = android.provider.Settings.Secure.getString(contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        val component = ComponentName(this, ConnectivityPanelAssistantService::class.java).flattenToString()
        panelAccessibilityGranted = enabled.split(':').any { it.equals(component, ignoreCase = true) }
    }

    override fun onStop() {
        monitor.stop()
        runCatching { unregisterReceiver(guardianReceiver) }
        runCatching { unregisterReceiver(panelAssistantReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        super.onStop()
    }
}

private enum class SecurityModule { FIND_DEVICE, SIM, THEFT_ALARM, ACCOUNT }

@Composable
private fun SectionHeading(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, color = Accent, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
        Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun FeatureCard(icon: ImageVector, title: String, description: String, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Card(modifier = modifier.height(112.dp).clickable(onClick = onClick), colors = CardDefaults.cardColors(containerColor = Panel), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxSize().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = title, tint = Accent, modifier = Modifier.size(26.dp))
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(description, color = Muted, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun HealthRow(label: String, value: String, healthy: Boolean) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), color = Color(0xFFD5DDEC), style = MaterialTheme.typography.bodyMedium)
        Text("●  $value", color = if (healthy) Good else Warning, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
    }
}
