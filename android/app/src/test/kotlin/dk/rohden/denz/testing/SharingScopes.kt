package dk.rohden.denz.testing

import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import org.junit.rules.ExternalResource
import org.robolectric.Shadows.shadowOf

/**
 * The sharing scopes of the schedule repositories a test builds. A shared calculation stops a moment after its last
 * collector, so it has to be joined before the database is closed and Robolectric replaces the application.
 */
internal class SharingScopes : ExternalResource() {
    private val jobs = mutableListOf<Job>()

    fun create(): CoroutineScope = CoroutineScope(SupervisorJob().also { jobs += it } + Dispatchers.Default)

    override fun after() = close()

    /** [pump] runs what the main dispatcher has been given, which the calculation needs to stop. */
    fun close(pump: () -> Unit = { shadowOf(Looper.getMainLooper()).idle() }) {
        jobs.forEach { it.cancel() }
        while (!jobs.all { it.isCompleted }) {
            pump()
            Thread.sleep(1)
        }
    }
}
