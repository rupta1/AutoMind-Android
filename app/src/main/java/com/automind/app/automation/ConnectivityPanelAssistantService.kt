package com.automind.app.automation

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Opt-in, user-triggered helper for the Android Internet connectivity panel.
 *
 * It only acts while a recovery request is pending and the foreground window
 * belongs to Android System UI or Settings. It never navigates other apps.
 */
class ConnectivityPanelAssistantService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var fallbackScheduled = false
    private var recoveryReceiver: android.content.BroadcastReceiver? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val receiver = object : android.content.BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action != ACTION_AUTO_RECOVERY) return
                val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_AUTO_BACKGROUND, false)) return
                prefs.edit().putBoolean(KEY_PENDING, true).putString(KEY_STAGE, STAGE_WIFI).apply()
                openInternetPanel()
            }
        }
        recoveryReceiver = receiver
        val filter = android.content.IntentFilter(ACTION_AUTO_RECOVERY)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_PENDING, false)) return
        val packageName = event?.packageName?.toString().orEmpty()
        if (!isSystemConnectivityUi(packageName)) return

        when (prefs.getString(KEY_STAGE, STAGE_WIFI)) {
            STAGE_WIFI -> {
                when (toggleIfOff(rootInActiveWindow, WIFI_LABELS)) {
                    ToggleResult.TURNED_ON -> {
                        prefs.edit().putString(KEY_STAGE, STAGE_MOBILE).apply()
                        setStatus("Wi-Fi activation requested. Preparing to enable mobile networks too.")
                        scheduleMobileStep()
                    }
                    ToggleResult.ALREADY_ON -> {
                        prefs.edit().putString(KEY_STAGE, STAGE_MOBILE).apply()
                        setStatus("Wi-Fi is already on. Preparing to enable mobile networks too.")
                        scheduleMobileStep()
                    }
                    ToggleResult.NOT_FOUND -> setStatus("Wi-Fi switch not identified. No control was changed.")
                    ToggleResult.AMBIGUOUS -> setStatus("Wi-Fi control was ambiguous. No control was changed.")
                }
            }
            STAGE_MOBILE -> attemptMobileToggle(rootInActiveWindow)
        }
    }

    /**
     * The Internet panel may dismiss itself after the Wi-Fi switch is touched.
     * Reopen it only if it is no longer the active System UI/Settings window,
     * then wait for the next accessibility event to locate the mobile switch.
     */
    private fun scheduleMobileStep() {
        if (fallbackScheduled) return
        fallbackScheduled = true
        handler.postDelayed({
            fallbackScheduled = false
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_PENDING, false)) return@postDelayed
            val currentPackage = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (isSystemConnectivityUi(currentPackage)) {
                attemptMobileToggle(rootInActiveWindow)
            } else {
                setStatus("Opening the Internet panel again to enable mobile networks.")
                openInternetPanel()
            }
        }, MOBILE_STEP_DELAY_MS)
    }

    private fun attemptMobileToggle(root: AccessibilityNodeInfo?) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_PENDING, false)) return
        when (toggleIfOff(root, MOBILE_LABELS)) {
            ToggleResult.TURNED_ON -> finish("Wi-Fi and mobile networks activation requested.")
            ToggleResult.ALREADY_ON -> finish("Wi-Fi and mobile networks are already enabled.")
            ToggleResult.NOT_FOUND -> setStatus("Mobile networks switch not identified yet. Waiting for the panel controls.")
            ToggleResult.AMBIGUOUS -> finish("Mobile networks control was ambiguous. No mobile control was changed.")
        }
    }

    private fun openInternetPanel() {
        val action = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
        runCatching {
            startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            runCatching {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.onFailure {
                finish("Could not reopen Android Internet settings. Mobile networks were not changed.")
            }
        }
    }

    private fun toggleIfOff(root: AccessibilityNodeInfo?, labels: Set<String>): ToggleResult {
        if (root == null) return ToggleResult.NOT_FOUND
        val candidates = mutableListOf<AccessibilityNodeInfo>()
        collectSwitchCandidates(root, labels, candidates)
        if (candidates.isEmpty()) return ToggleResult.NOT_FOUND
        if (candidates.size != 1) return ToggleResult.AMBIGUOUS
        val target = candidates.single()
        if (target.isChecked) return ToggleResult.ALREADY_ON
        val clicked = clickNodeOrClickableParent(target)
        return if (clicked) ToggleResult.TURNED_ON else ToggleResult.AMBIGUOUS
    }

    private fun collectSwitchCandidates(
        node: AccessibilityNodeInfo,
        labels: Set<String>,
        output: MutableList<AccessibilityNodeInfo>
    ) {
        val description = node.contentDescription?.toString().orEmpty().lowercase()
        val text = node.text?.toString().orEmpty().trim().lowercase()
        val labelMatch = labels.any { label ->
            description.contains(label) || text == label
        }
        if (labelMatch) {
            // OEM panels often expose the label and the switch as sibling nodes.
            // Inspect only this labelled row and its immediate parent, not the
            // whole window, so an unrelated toggle cannot be selected.
            collectInteractiveControls(node, output)
            node.parent?.let { parent -> collectInteractiveControls(parent, output) }
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child -> collectSwitchCandidates(child, labels, output) }
        }
    }

    private fun collectInteractiveControls(
        node: AccessibilityNodeInfo,
        output: MutableList<AccessibilityNodeInfo>
    ) {
        val cls = node.className?.toString().orEmpty()
        val isSwitch = cls.contains("switch", ignoreCase = true) ||
            cls.contains("checkbox", ignoreCase = true) ||
            (node.isCheckable && node.isClickable)
        if (isSwitch && node.isVisibleToUser && output.none { it == node }) {
            output += node
        }
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child -> collectInteractiveControls(child, output) }
        }
    }

    private fun clickNodeOrClickableParent(node: AccessibilityNodeInfo): Boolean {
        if (node.isClickable) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        var parent = node.parent
        repeat(3) {
            if (parent != null && parent.isClickable) return parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            parent = parent?.parent
        }
        return false
    }

    private fun hasValidatedInternet(): Boolean {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun isSystemConnectivityUi(packageName: String): Boolean =
        packageName == "com.android.systemui" ||
            packageName == "com.android.settings" ||
            packageName.endsWith(".systemui")

    private fun setStatus(message: String) {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_STATUS, message).apply()
        sendBroadcast(Intent(ACTION_STATUS).setPackage(packageName))
    }

    private fun finish(message: String) {
        handler.postDelayed({
            val online = hasValidatedInternet()
            val result = if (online) "Recovery completed. Android reports validated internet. $message"
                else "Recovery attempt finished, but Android still reports no validated internet. $message"
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_PENDING, false).putString(KEY_STAGE, STAGE_WIFI).apply()
            setStatus(result)
            postResultNotification(if (online) "AutoMind recovery successful" else "AutoMind recovery unsuccessful", result)
        }, VERIFY_DELAY_MS)
    }
    override fun onInterrupt() {
        setStatus("Accessibility interaction interrupted.")
    }

    private fun postResultNotification(title: String, message: String) {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(RESULT_CHANNEL, "Recovery results", NotificationManager.IMPORTANCE_DEFAULT))
        }
        manager.notify(RESULT_ID, NotificationCompat.Builder(this, RESULT_CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title).setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true).build())
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        recoveryReceiver?.let { runCatching { unregisterReceiver(it) } }
        super.onDestroy()
    }

    private enum class ToggleResult { TURNED_ON, ALREADY_ON, NOT_FOUND, AMBIGUOUS }

    companion object {
        const val PREFS = "automind_panel_assistant"
        const val ACTION_STATUS = "com.automind.app.action.PANEL_ASSISTANT_STATUS"
        const val ACTION_AUTO_RECOVERY = "com.automind.app.action.AUTO_PANEL_RECOVERY"
        private const val RESULT_CHANNEL = "automind_recovery_results"
        private const val RESULT_ID = 7203
        private const val VERIFY_DELAY_MS = 8_000L
        const val KEY_ENABLED = "enabled"
        const val KEY_AUTO_BACKGROUND = "auto_background"
        const val KEY_PENDING = "pending"
        const val KEY_STAGE = "stage"
        const val KEY_STATUS = "status"
        const val STAGE_WIFI = "wifi"
        const val STAGE_MOBILE = "mobile"
        private const val MOBILE_STEP_DELAY_MS = 900L
        private val WIFI_LABELS = setOf("wi-fi", "wifi")
        private val MOBILE_LABELS = setOf("mobile networks", "mobile network", "mobile data")

        fun requestRecovery(context: Context) {
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            prefs.edit().putBoolean(KEY_PENDING, true).putString(KEY_STAGE, STAGE_WIFI)
                .putString(KEY_STATUS, "Waiting for Android Internet panel to become visible.")
                .apply()
            val panelAction = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
                Settings.Panel.ACTION_INTERNET_CONNECTIVITY else Settings.ACTION_WIRELESS_SETTINGS
            val panelIntent = Intent(panelAction).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(panelIntent) }
                .onFailure {
                    runCatching {
                        context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }.onFailure {
                        prefs.edit().putBoolean(KEY_PENDING, false).putString(KEY_STATUS, "Could not open Android Internet settings.").apply()
                    }
                }
        }
    }
}
