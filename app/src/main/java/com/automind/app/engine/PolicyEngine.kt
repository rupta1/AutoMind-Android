package com.ruhxmind.app.engine
import com.ruhxmind.app.network.NetworkMonitor
object PolicyEngine {
    data class Advice(val level: String, val headline: String, val detail: String)
    fun evaluate(s: NetworkMonitor.Snapshot): Advice = when {
        !s.connected -> Advice("ACTION REQUIRED", "No active network", "Check airplane mode, Wi-Fi/mobile data state, signal, and network availability.")
        !s.validatedInternet -> Advice("WARNING", "Internet is not validated", "Check captive portal sign-in, router status, or upstream connectivity.")
        s.metered -> Advice("INFO", "Metered connection", "Internet is available. Keep background transfers conservative.")
        else -> Advice("HEALTHY", "Connectivity healthy", "Android reports validated internet access on an unmetered connection.")
    }
}
