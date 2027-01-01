package com.automind.app.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.os.IBinder
import com.automind.app.BuildConfig
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/** Owns the explicitly authorized Shizuku UserService binding. */
class ShizukuUserServiceController(
    private val packageName: String,
    private val onStateChanged: (String) -> Unit
) {
    private val worker = Executors.newSingleThreadExecutor()
    @Volatile private var remote: IPrivilegedService? = null
    @Volatile private var binding = false

    private val args by lazy {
        Shizuku.UserServiceArgs(ComponentName(packageName, PrivilegedUserService::class.java.name))
            .daemon(false).processNameSuffix("automind_service")
            .tag("automind-privileged-service").version(2).debuggable(BuildConfig.DEBUG)
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            remote = IPrivilegedService.Stub.asInterface(service)
            binding = true
            onStateChanged("Privileged service connected.")
        }
        override fun onServiceDisconnected(name: ComponentName?) {
            remote = null
            binding = false
            onStateChanged("Privileged service disconnected.")
        }
    }

    fun bind() {
        if (binding || remote != null) { onStateChanged("Privileged service is already connected."); return }
        if (!Shizuku.pingBinder()) { onStateChanged("Shizuku is not running."); return }
        if (!readShizukuStatus().authorized) { onStateChanged("Grant AutoMind permission in Shizuku first."); return }
        runCatching {
            Shizuku.bindUserService(args, connection)
            binding = true
            onStateChanged("Starting privileged service…")
        }.onFailure {
            binding = false
            onStateChanged("Could not bind service: ${it.message ?: it.javaClass.simpleName}")
        }
    }

    fun isConnected(): Boolean = remote != null

    fun inspectIdentity(onResult: (String) -> Unit) = submit {
        remote?.getRuntimeIdentity() ?: "Privileged service is not connected."
    }.alsoResult(onResult)

    fun inspectRadioState(onResult: (String) -> Unit) = submit {
        remote?.getRadioState() ?: "Privileged service is not connected."
    }.alsoResult(onResult)

    fun executeAction(actionId: String, onResult: (String) -> Unit) {
        require(actionId in ALLOWED_ACTIONS) { "Unsupported action." }
        submit { remote?.executeAction(actionId) ?: "Privileged service is not connected." }.alsoResult(onResult)
    }

    fun runDiagnostic(diagnosticId: String, onResult: (String) -> Unit) {
        require(diagnosticId in ALLOWED_IDS) { "Unsupported diagnostic." }
        submit { remote?.runDiagnostic(diagnosticId) ?: "Privileged service is not connected." }.alsoResult(onResult)
    }

    fun runAllDiagnostics(onResult: (String) -> Unit) {
        worker.execute {
            val binder = remote
            val result = if (binder == null) "Privileged service is not connected."
            else ALLOWED_IDS.joinToString("\n\n") { id ->
                runCatching { "[$id]\n${binder.runDiagnostic(id)}" }
                    .getOrElse { "[$id]\nFailed: ${it.message ?: it.javaClass.simpleName}" }
            }.take(20_000)
            onResult(result)
        }
    }

    private fun submit(block: () -> String): ResultTask = ResultTask {
        runCatching(block).getOrElse { "Service call failed: ${it.message ?: it.javaClass.simpleName}" }
    }

    private inner class ResultTask(private val task: () -> String) {
        fun alsoResult(callback: (String) -> Unit) { worker.execute { callback(task()) } }
    }

    fun unbind() {
        if (!binding && remote == null) return
        remote = null
        binding = false
        runCatching { Shizuku.unbindUserService(args, connection, true) }
            .onFailure { onStateChanged("Unbind failed: ${it.message ?: it.javaClass.simpleName}") }
        onStateChanged("Privileged service stopped.")
    }

    fun close() { unbind(); worker.shutdownNow() }

    private companion object {
        val ALLOWED_IDS = setOf("interfaces", "routes", "wifi", "connectivity")
        val ALLOWED_ACTIONS = setOf("enable_wifi", "enable_mobile_data")
    }
}
