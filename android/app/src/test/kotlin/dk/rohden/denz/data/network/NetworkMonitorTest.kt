package dk.rohden.denz.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isTrue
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

    private fun activeNetworkWith(capability: Int) {
        val capabilities = ShadowNetworkCapabilities.newInstance()
        shadowOf(capabilities).addCapability(capability)
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, capabilities)
    }
}
