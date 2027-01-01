package com.automind.app.engine
import android.content.pm.PackageManager
import rikka.shizuku.Shizuku
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Fixed allow-list of read-only diagnostics; no arbitrary shell input is accepted. */
class DeviceDiagnostics {
    data class Result(val title: String, val output: String, val success: Boolean)
    private val executor = Executors.newSingleThreadExecutor()
    fun runNetworkDiagnostics(onResult: (Result) -> Unit) {
        executor.execute {
            val result = runCatching {
                check(Shizuku.pingBinder()) { "Shizuku is not running." }
                check(Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { "Shizuku authorization required." }
                val commands = listOf("Network interfaces" to arrayOf("ip", "-brief", "address"),
                    "Default routes" to arrayOf("ip", "route", "show", "default"), "Wi-Fi service" to arrayOf("dumpsys", "wifi"))
                val output = commands.joinToString("\n\n") { (title, argv) ->
                    val process = Shizuku.newProcess(argv, null, null)
                    try {
                        if (!process.waitFor(8, TimeUnit.SECONDS)) { process.destroy(); "$title: timed out" }
                        else {
                            val text = BufferedReader(InputStreamReader(process.inputStream)).use { it.readText().take(6000) }
                            "$title (exit ${process.exitValue()})\n$text"
                        }
                    } finally { runCatching { process.destroy() } }
                }
                Result("Network diagnostics", output.take(18000), true)
            }.getOrElse { Result("Network diagnostics", it.message ?: "Diagnostic failed", false) }
            onResult(result)
        }
    }
    fun close() { executor.shutdownNow() }
}
