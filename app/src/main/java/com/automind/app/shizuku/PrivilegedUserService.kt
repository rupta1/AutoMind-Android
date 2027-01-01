package com.automind.app.shizuku

import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Runs in Shizuku's shell/root UserService process.
 * Exposes only fixed, read-only diagnostics; no arbitrary command execution.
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

    override fun destroy() {
        // Shizuku calls this reserved AIDL method when removing/replacing the service.
        Thread {
            try { Thread.sleep(100) } catch (_: InterruptedException) { }
            System.exit(0)
        }.start()
    }

    private companion object {
        val ALLOWED_DIAGNOSTICS = mapOf(
            "interfaces" to arrayOf("ip", "-brief", "address"),
            "routes" to arrayOf("ip", "route", "show", "default"),
            "wifi" to arrayOf("dumpsys", "wifi"),
            "connectivity" to arrayOf("dumpsys", "connectivity")
        )
    }
}
