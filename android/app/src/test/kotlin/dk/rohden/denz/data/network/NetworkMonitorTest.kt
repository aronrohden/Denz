package dk.rohden.denz.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowNetworkCapabilities

@RunWith(RobolectricTestRunner::class)
class NetworkMonitorTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val monitor = ConnectivityNetworkMonitor(context)

    @Test
    fun anActiveNetworkWithInternetIsOnline() {
        activeNetworkWith(NetworkCapabilities.NET_CAPABILITY_INTERNET)

        assertThat(monitor.isOnline()).isTrue()
    }

    @Test
    fun anActiveNetworkWithoutInternetIsOffline() {
        activeNetworkWith(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)

        assertThat(monitor.isOnline()).isFalse()
    }

    @Test
    fun noActiveNetworkIsOffline() {
        shadowOf(connectivity).setActiveNetworkInfo(null)

        assertThat(monitor.isOnline()).isFalse()
    }

    @Test
    fun theNetworkIsListenedToOnlyWhileObserved() =
        runTest {
            val callbacks = { shadowOf(connectivity).networkCallbacks }
            activeNetworkWith(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            val changes = monitor.observe()
            assertThat(callbacks()).isEmpty()

            val seen = mutableListOf<Boolean>()
            val collection = launch(UnconfinedTestDispatcher(testScheduler)) { changes.collect { seen += it } }
            val callback = callbacks().single()
            val network = checkNotNull(connectivity.activeNetwork)
            callback.onLost(network)
            callback.onCapabilitiesChanged(network, capabilitiesWith(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            collection.cancelAndJoin()

            assertThat(seen).containsExactly(true, false, true)
            assertThat(callbacks()).isEmpty()
        }

    private fun activeNetworkWith(capability: Int) {
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilitiesWith(capability))
    }

    private fun capabilitiesWith(capability: Int): NetworkCapabilities =
        ShadowNetworkCapabilities.newInstance().also { shadowOf(it).addCapability(capability) }
}
