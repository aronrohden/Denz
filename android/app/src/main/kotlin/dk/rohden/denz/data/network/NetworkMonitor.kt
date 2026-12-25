package dk.rohden.denz.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

interface NetworkMonitor {
    fun isOnline(): Boolean

    /** [isOnline], again on every change. Listens to the network only while collected. */
    fun observe(): Flow<Boolean>
}

class ConnectivityNetworkMonitor
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) : NetworkMonitor {
        private val connectivity get() = context.getSystemService(ConnectivityManager::class.java)

        override fun isOnline(): Boolean = connectivity.getNetworkCapabilities(connectivity.activeNetwork).hasInternet()

        override fun observe(): Flow<Boolean> =
            callbackFlow {
                val callback =
                    object : ConnectivityManager.NetworkCallback() {
                        override fun onCapabilitiesChanged(
                            network: Network,
                            networkCapabilities: NetworkCapabilities,
                        ) {
                            trySend(networkCapabilities.hasInternet())
                        }

                        override fun onLost(network: Network) {
                            trySend(false)
                        }
                    }
                // Without a network the callback stays silent.
                trySend(isOnline())
                connectivity.registerDefaultNetworkCallback(callback)
                awaitClose { connectivity.unregisterNetworkCallback(callback) }
            }.conflate().distinctUntilChanged()

        private fun NetworkCapabilities?.hasInternet(): Boolean =
            this?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
    }
