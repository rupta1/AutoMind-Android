package com.automind.app.shizuku

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Owns Shizuku binder and permission listener registration for the foreground UI.
 * Listener registration is paired in start()/stop() to avoid leaking an Activity.
 */
class ShizukuController(
    private val onStatusChanged: (ShizukuStatus) -> Unit,
    private val onPermissionMessage: (String) -> Unit
) {
    private var started = false

    private val binderReceived = Shizuku.OnBinderReceivedListener {
        publishStatus()
    }
    private val binderDead = Shizuku.OnBinderDeadListener {
        onPermissionMessage("Shizuku service disconnected.")
        publishStatus()
    }
    private val permissionResult = Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
        if (requestCode == REQUEST_CODE) {
            onPermissionMessage(
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    "Shizuku permission granted."
                } else {
                    "Shizuku permission denied."
                }
            )
            publishStatus()
        }
    }

    fun start() {
        if (started) return
        started = true
        Shizuku.addBinderReceivedListenerSticky(binderReceived)
        Shizuku.addBinderDeadListener(binderDead)
        Shizuku.addRequestPermissionResultListener(permissionResult)
        publishStatus()
    }

    fun stop() {
        if (!started) return
        started = false
        Shizuku.removeBinderReceivedListener(binderReceived)
        Shizuku.removeBinderDeadListener(binderDead)
        Shizuku.removeRequestPermissionResultListener(permissionResult)
    }

    fun requestPermission() {
        val status = readShizukuStatus()
        when {
            !status.available -> onPermissionMessage("Start Shizuku first, then refresh this screen.")
            status.authorized -> onPermissionMessage("AutoMind is already authorized.")
            else -> runCatching { Shizuku.requestPermission(REQUEST_CODE) }
                .onFailure { onPermissionMessage(it.message ?: "Could not request Shizuku permission.") }
        }
        publishStatus()
    }

    private fun publishStatus() = onStatusChanged(readShizukuStatus())

    private companion object {
        const val REQUEST_CODE = 4107
    }
}
