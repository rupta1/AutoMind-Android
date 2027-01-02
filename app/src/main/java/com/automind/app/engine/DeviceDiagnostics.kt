package com.ruhxmind.app.engine

/** Legacy direct-process diagnostics are intentionally disabled.
 * All privileged diagnostics are routed through the Shizuku AIDL UserService.
 */
class DeviceDiagnostics {
    data class Result(val title: String, val output: String, val success: Boolean)

    fun runNetworkDiagnostics(onResult: (Result) -> Unit) {
        onResult(
            Result(
                "Network diagnostics",
                "Use the Privileged UserService diagnostics panel. Direct Shizuku process execution is not supported by the current Shizuku API.",
                false
            )
        )
    }

    fun close() = Unit
}
