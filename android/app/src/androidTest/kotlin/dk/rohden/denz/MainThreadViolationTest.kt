package dk.rohden.denz

import android.os.StrictMode
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEmpty
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class MainThreadViolationTest {
    @Test
    fun aMainThreadFileReadInAppCodeIsReportedNamingTheAccess() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val file = File(instrumentation.targetContext.cacheDir, "main-thread-read.txt").apply { writeText("data") }
        val reported = mutableListOf<ViolationAction>()
        lateinit var threadPolicy: StrictMode.ThreadPolicy
        lateinit var vmPolicy: StrictMode.VmPolicy
        var readContent = ""

        instrumentation.runOnMainSync {
            threadPolicy = StrictMode.getThreadPolicy()
            vmPolicy = StrictMode.getVmPolicy()
            installStrictMode(Runnable::run, reported::add)
            readContent = file.readText()
        }
        instrumentation.runOnMainSync {
            StrictMode.setThreadPolicy(threadPolicy)
            StrictMode.setVmPolicy(vmPolicy)
        }

        assertThat(readContent).isEqualTo("data")
        assertThat(reported).isNotEmpty()
        reported.forEach { action ->
            assertThat(action).isInstanceOf<ViolationAction.Crash>()
            assertThat(action.message).contains("disk read")
        }
    }
}
