package com.automind.app.shizuku

import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Runs in Shizuku's shell/root UserService process.
 * Exposes fixed diagnostics and two explicit, user-enabled radio recovery actions.
 */
class PrivilegedUserService : IPrivilegedService.Stub() {

    override fun getRuntimeIdentity(): String {
        val uid = Process.myUid()
        val role = when (uid) {
            0 -> "root"
            2000 -> "shell"
            else -> "uid=$uid"
        }
        return "AutoMind privileged service active ($role, pid=${Process.myPid()})"
    }

    override fun runDiagnostic(diagnosticId: String): String {
        val command = ALLOWED_DIAGNOSTICS[diagnosticId]
            ?: return "Rejected: diagnostic is not in the allow-list."
        return runCatching {
            val process = Runtime.getRuntime().exec(command)
            if (!process.waitFor(8, TimeUnit.SECONDS)) {
                process.destroy()
                return "Timed out after 8 seconds."
            }
            val stdout = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().take(8_000) }
            val stderr = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText().take(1_000) }
            val result = stdout.ifBlank { stderr.ifBlank { "No output." } }
            "exit=${process.exitValue()}\n${result}"
        }.getOrElse { "Diagnostic failed: ${it.message ?: it.javaClass.simpleName}" }
    }

    override fun executeAction(actionId: String): String {\n        val command = ALLOWED_ACTIONS[actionId]\n            ?: return "Rejected: action is not in the allow-list."\n        return runCatching {\n            val process = Runtime.getRuntime().exec(command)\n            if (!process.waitFor(8, TimeUnit.SECONDS)) {\n                process.destroy()\n                return "Timed out while requesting $actionId."\n            }\n            val output = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().take(2_000) }\n            val error = BufferedReader(InputStreamReader(process.errorStream)).use { it.readText().take(1_000) }\n            "exit=${process.exitValue()}\\n" + (output.ifBlank { error.ifBlank { "Command completed without output." } })\n        }.getOrElse { "Action failed: ${it.message ?: it.javaClass.simpleName}" }\n    }\n\n    override fun destroy() {
        // Shizuku calls this reserved AIDL method when removing/replacing the service.
        Thread {
            try { Thread.sleep(100) } catch (_: InterruptedException) { }
            System.exit(0)
        }.start()
    }

    private companion object {
        val ALLOWED_ACTIONS = mapOf(\n            "enable_wifi" to arrayOf("svc", "wifi", "enable"),\n            "enable_mobile_data" to arrayOf("svc", "data", "enable")\n        )\n        val ALLOWED_DIAGNOSTICS = mapOf(
            "interfaces" to arrayOf("ip", "-brief", "address"),
            "routes" to arrayOf("ip", "route", "show", "default"),
            "wifi" to arrayOf("dumpsys", "wifi"),
            "connectivity" to arrayOf("dumpsys", "connectivity")
        )
    }
}
