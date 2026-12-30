package org.marareih.haolei.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.stateIn
import org.marareih.haolei.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton

data class NetworkStatus(
    /** A network with validated internet access is available. */
    val isOnline: Boolean,
    /** The active network is metered (typically mobile data). */
    val isMetered: Boolean,
) {
    companion object {
        val OFFLINE = NetworkStatus(isOnline = false, isMetered = true)
    }
}

/** Source of truth for "can we reach the internet right now". Everything else in the app treats offline as normal. */
interface NetworkMonitor {
    val status: StateFlow<NetworkStatus>
}

@Singleton
class AndroidNetworkMonitor @Inject constructor(
    @ApplicationContext context: Context,
    @ApplicationScope scope: CoroutineScope,
) : NetworkMonitor {
    private val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    override val status: StateFlow<NetworkStatus> = callbackFlow {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(read(network))
            }

            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                trySend(read(network, capabilities))
            }

            override fun onLost(network: Network) {
                trySend(NetworkStatus.OFFLINE)
            }
        }
        manager.registerDefaultNetworkCallback(callback)
        trySend(read(manager.activeNetwork))
        awaitClose { manager.unregisterNetworkCallback(callback) }
    }.distinctUntilChanged()
        .stateIn(scope, SharingStarted.Eagerly, read(manager.activeNetwork))

    private fun read(network: Network?, caps: NetworkCapabilities? = null): NetworkStatus {
        val capabilities = caps ?: network?.let { manager.getNetworkCapabilities(it) } ?: return NetworkStatus.OFFLINE
        val online = capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        return NetworkStatus(
            isOnline = online,
            isMetered = !capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED),
        )
    }
}
