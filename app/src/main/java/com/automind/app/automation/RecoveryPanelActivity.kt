package com.automind.app.automation

import android.app.Activity
import android.os.Bundle

/**
 * Notification-tap trampoline. Because the user explicitly tapped the
 * notification, it can open the system Internet panel from the background.
 */
class RecoveryPanelActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ConnectivityPanelAssistantService.requestRecovery(this)
        finish()
    }
}
