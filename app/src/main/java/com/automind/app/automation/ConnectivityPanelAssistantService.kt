package com.automind.app.automation

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Handler
import android.os.Looper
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

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_PENDING, false)) return
        val packageName = event?.packageName?.toString().orEmpty()
        if (!isSystemConnectivityUi(packageName)) return
        if (prefs.getString(KEY_STAGE, STAGE_WIFI) == STAGE_WIFI) {
            val outcome = toggleIfOff(rootInActiveWindow, WIFI_LABELS)
            when (outcome) {
                ToggleResult.TURNED_ON -> {
                    setStatus("Wi-Fi activation requested. Waiting up to 20 seconds for validated internet.")
                    prefs.edit().putString(KEY_STAGE, STAGE_WAIT_WIFI).apply()
                    scheduleMobileFallback()
                }
                ToggleResult.ALREADY_ON -> {
                    setStatus("Wi-Fi is already on. Waiting for validated internet before considering mobile fallback.")
                    prefs.edit().putString(KEY_STAGE, STAGE_WAIT_WIFI).apply()
                    scheduleMobileFallback()
                }
                ToggleResult.NOT_FOUND -> setStatus("Wi-Fi switch not identified. No control was changed.")
                ToggleResult.AMBIGUOUS -> setStatus("Wi-Fi control was ambiguous. No control was changed.")
            }
        }
    }

    private fun scheduleMobileFallback() {
        if (fallbackScheduled) return
        fallbackScheduled = true
        handler.postDelayed({
            fallbackScheduled = false
            val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!prefs.getBoolean(KEY_ENABLED, false) || !prefs.getBoolean(KEY_PENDING, false)) return@postDelayed
            if (hasValidatedInternet()) {
                finish("Internet recovered after Wi-Fi activation. Mobile fallback was not needed.")
                return@postDelayed
            }
            val packageName = rootInActiveWindow?.let { root ->
                root.packageName?.toString()
            }.orEmpty()
            if (!isSystemConnectivityUi(packageName)) {
                setStatus("Wi-Fi did not recover internet. Reopen the Internet panel and press Run recovery again to allow mobile fallback.")
                prefs.edit().putBoolean(KEY_PENDING, false).apply()
                return@postDelayed
            }
            when (toggleIfOff(rootInActiveWindow, MOBILE_LABELS)) {
                ToggleResult.TURNED_ON -> finish("Mobile-network activation requested after Wi-Fi failed to obtain validated internet.")
                ToggleResult.ALREADY_ON -> finish("Mobile networks were already on; Android will choose the available default network.")
                ToggleResult.NOT_FOUND -> finish("Mobile-network switch not identified. No control was changed.")
                ToggleResult.AMBIGUOUS -> finish("Mobile-network control was ambiguous. No control was changed.")
            }
        }, WIFI_WAIT_MS)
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
        val cls = node.className?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty().lowercase()
        val text = node.text?.toString().orEmpty().lowercase()
        val isSwitch = cls.contains("switch", ignoreCase = true) ||
            cls.contains("checkbox", ignoreCase = true) ||
            (node.isCheckable && node.isClickable)
        val labelMatch = labels.any { label -> description.contains(label) || text == label }
        if (isSwitch && labelMatch && node.isVisibleToUser) output += node
        for (i in 0 until node.childCount) node.getChild(i)?.let { child ->
            collectSwitchCandidates(child, labels, output)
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
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(KEY_PENDING, false).putString(KEY_STAGE, STAGE_WIFI).apply()
        setStatus(message)
    }

    override fun onInterrupt() {
        setStatus("Accessibility interaction interrupted.")
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private enum class ToggleResult { TURNED_ON, ALREADY_ON, NOT_FOUND, AMBIGUOUS }

    companion object {
        const val PREFS = "automind_panel_assistant"
        const val ACTION_STATUS = "com.automind.app.action.PANEL_ASSISTANT_STATUS"
        const val KEY_ENABLED = "enabled"
        const val KEY_PENDING = "pending"
        const val KEY_STAGE = "stage"
        const val KEY_STATUS = "status"
        const val STAGE_WIFI = "wifi"
        const val STAGE_WAIT_WIFI = "wait_wifi"
        private const val WIFI_WAIT_MS = 20_000L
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
                    context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
        }
    }
}
