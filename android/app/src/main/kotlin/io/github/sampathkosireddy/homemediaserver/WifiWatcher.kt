package io.github.sampathkosireddy.homemediaserver

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import io.github.sampathkosireddy.homemediaserver.dlna.LanAddress
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.concurrent.ConcurrentHashMap

/**
 * Tracks the phone's IPv4 address on Wi-Fi (or Ethernet), which is what the TV
 * must use. The mobile-data address and VPNs are never advertised.
 */
class WifiWatcher(context: Context) {
    private val connectivity = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val links = ConcurrentHashMap<Network, LinkProperties>()
    private val _address = MutableStateFlow<LanAddress?>(null)
    val address: StateFlow<LanAddress?> = _address
    private var registered = false

    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(network: Network, linkProperties: LinkProperties) {
            links[network] = linkProperties
            update()
        }

        override fun onLost(network: Network) {
            links.remove(network)
            update()
        }
    }

    fun start() {
        if (registered) return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)  // a home LAN needn't reach the internet
            .build()
        connectivity.registerNetworkCallback(request, callback)
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { connectivity.unregisterNetworkCallback(callback) }
        registered = false
        links.clear()
        _address.value = null
    }

    private fun update() {
        val found = links.values.firstNotNullOfOrNull { lp ->
            val ip = lp.linkAddresses.map { it.address }
                .firstOrNull { it is Inet4Address && !it.isLoopbackAddress && !it.isLinkLocalAddress } as Inet4Address?
            ip?.let { LanAddress(it, lp.interfaceName?.let { name -> runCatching { NetworkInterface.getByName(name) }.getOrNull() }) }
        }
        if (found?.ip != _address.value?.ip || found?.iface?.name != _address.value?.iface?.name) {
            _address.value = found
        }
    }
}
