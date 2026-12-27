package com.resqnet.data.model

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

data class ConnectivitySnapshot(
    val internetAvailable: Boolean = false,
    val validated: Boolean = false,
    val networkType: String? = null
) {
    val isOffline: Boolean get() = !internetAvailable
}

/** Reads the real connectivity state; the app never fakes an online/offline indicator. */
object ConnectivityProbe {
    fun snapshot(context: Context): ConnectivitySnapshot {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return ConnectivitySnapshot()
        val network = manager.activeNetwork ?: return ConnectivitySnapshot()
        val capabilities = manager.getNetworkCapabilities(network) ?: return ConnectivitySnapshot()
        val hasInternet = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val validated = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val type = when {
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> null
        }
        return ConnectivitySnapshot(
            internetAvailable = hasInternet,
            validated = validated,
            networkType = type
        )
    }
}
