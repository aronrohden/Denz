package dk.rohden.denz

import android.os.StrictMode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StrictModeInstalledTest {
    @Test
    fun theApplicationInstallsTheDiskNetworkAndVmPoliciesWithAViolationListenerAtStartup() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val expectedThreadPolicy =
            StrictMode.ThreadPolicy
                .Builder()
                .detectDiskReads()
                .detectDiskWrites()
                .detectNetwork()
                .penaltyListener(Runnable::run) {}
                .build()
        val expectedVmPolicy =
            StrictMode.VmPolicy
                .Builder()
                .detectLeakedClosableObjects()
                .detectUntaggedSockets()
                .penaltyListener(Runnable::run) {}
                .build()
        var threadPolicy: StrictMode.ThreadPolicy? = null
        var vmPolicy: StrictMode.VmPolicy? = null

        instrumentation.runOnMainSync {
            threadPolicy = StrictMode.getThreadPolicy()
            vmPolicy = StrictMode.getVmPolicy()
        }

        assertThat(instrumentation.targetContext.applicationContext::class).isEqualTo(DenzApplication::class)
        assertThat(threadPolicy.toString()).isEqualTo(expectedThreadPolicy.toString())
        assertThat(vmPolicy.toString()).isEqualTo(expectedVmPolicy.toString())
    }
}
