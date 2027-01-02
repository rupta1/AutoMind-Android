package com.ruhxmind.app.network
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities

class NetworkMonitor(context: Context) {
    private val manager = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    data class Snapshot(val connected: Boolean, val validatedInternet: Boolean, val transport: String, val metered: Boolean) {
        val summary get() = when { !connected -> "Disconnected"; validatedInternet -> "Internet available"; else -> "Connected · internet not validated" }
    }
    interface Listener { fun onNetworkChanged(snapshot: Snapshot) }
    private var listener: Listener? = null
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) = publish()
        override fun onLost(network: Network) = publish()
        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = publish()
    }
    fun start(listener: Listener) { this.listener = listener; runCatching { manager.registerDefaultNetworkCallback(callback) }; publish() }
    fun stop() { runCatching { manager.unregisterNetworkCallback(callback) }; listener = null }
    private fun publish() {
        val caps = manager.activeNetwork?.let(manager::getNetworkCapabilities)
        val transport = when {
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true -> "Ethernet"
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true -> "VPN"
            caps != null -> "Other"; else -> "None"
        }
        listener?.onNetworkChanged(Snapshot(caps != null, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
            transport, caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) != true))
    }
}
