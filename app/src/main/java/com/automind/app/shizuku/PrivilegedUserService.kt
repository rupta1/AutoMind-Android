package com.automind.app.shizuku

import android.os.Process
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/** Shizuku UserService exposing a strict allow-list of diagnostics and recovery operations. */
class PrivilegedUserService : IPrivilegedService.Stub() {
    override fun getRuntimeIdentity(): String {
        val uid = Process.myUid()
        val role = when (uid) { 0 -> "root"; 2000 -> "shell"; else -> "uid=$uid" }
        return "AutoMind privileged service active ($role, pid=${Process.myPid()})"
    }

    override fun runDiagnostic(diagnosticId: String): String {
        val command = DIAGNOSTICS[diagnosticId] ?: return "Rejected: diagnostic is not allow-listed."
        return runCommand(command)
    }

    override fun executeAction(actionId: String): String {
        val command = ACTIONS[actionId] ?: return "Rejected: action is not allow-listed."
        return runCommand(command)
    }

    override fun getRadioState(): String {
        val wifi = runCommand(arrayOf("cmd", "wifi", "status"))
        val mobile = runCommand(arrayOf("settings", "get", "global", "mobile_data"))
        return "WIFI_STATE_BEGIN\n$wifi\nWIFI_STATE_END\nMOBILE_DATA_STATE_BEGIN\n$mobile\nMOBILE_DATA_STATE_END"
    }

    private fun runCommand(command: Array<String>): String = runCatching {
        val process = Runtime.getRuntime().exec(command)
        val stdout = StringBuilder()
        val stderr = StringBuilder()
        val outThread = Thread {
            BufferedReader(InputStreamReader(process.inputStream)).use { reader ->
                val buffer = CharArray(1024)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0 || stdout.length >= 8_000) break
                    stdout.append(buffer, 0, minOf(count, 8_000 - stdout.length))
                }
            }
        }
        val errThread = Thread {
            BufferedReader(InputStreamReader(process.errorStream)).use { reader ->
                val buffer = CharArray(512)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0 || stderr.length >= 1_000) break
                    stderr.append(buffer, 0, minOf(count, 1_000 - stderr.length))
                }
            }
        }
        outThread.start()
        errThread.start()
        if (!process.waitFor(8, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            outThread.join(500)
            errThread.join(500)
            return "Timed out after 8 seconds."
        }
        outThread.join(500)
        errThread.join(500)
        "exit=${process.exitValue()}\n" + stdout.toString().ifBlank { stderr.toString().ifBlank { "No output." } }
    }.getOrElse { "Command failed: ${it.message ?: it.javaClass.simpleName}" }

    override fun destroy() {
        Thread {
            try { Thread.sleep(100) } catch (_: InterruptedException) { }
            System.exit(0)
        }.start()
    }

    private companion object {
        val ACTIONS = mapOf(
            "enable_wifi" to arrayOf("svc", "wifi", "enable"),
            "enable_mobile_data" to arrayOf("svc", "data", "enable")
        )
        val DIAGNOSTICS = mapOf(
            "interfaces" to arrayOf("ip", "-brief", "address"),
            "routes" to arrayOf("ip", "route", "show", "default"),
            "wifi" to arrayOf("dumpsys", "wifi"),
            "connectivity" to arrayOf("dumpsys", "connectivity")
        )
    }
}
