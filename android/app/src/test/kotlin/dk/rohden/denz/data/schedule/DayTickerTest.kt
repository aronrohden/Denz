package dk.rohden.denz.data.schedule

import android.app.Application
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@OptIn(ExperimentalCoroutinesApi::class)
class DayTickerTest {
    @Test
    fun emitsTheNextLocalDateWhenMidnightPasses() =
        runTest {
            val clock = MutableTestClock(Instant.parse("2026-12-20T23:59:00Z"))
            val ticker = ticker(clock, StandardTestDispatcher(testScheduler)) { ZoneId.of("UTC") }

            ticker.today.test {
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 20))
                clock.now = Instant.parse("2026-12-21T00:00:00Z")
                advanceTimeBy(60_000)
                runCurrent()
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 21))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun localMidnightAcrossTheCopenhagenSpringDstChangeEmitsTheNewDate() =
        runTest {
            val clock = MutableTestClock(Instant.parse("2027-03-27T22:59:00Z"))
            val ticker = ticker(clock, StandardTestDispatcher(testScheduler)) { ZoneId.of("Europe/Copenhagen") }

            ticker.today.test {
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2027, 3, 27))
                clock.now = Instant.parse("2027-03-27T23:00:00Z")
                advanceTimeBy(60_000)
                runCurrent()
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2027, 3, 28))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun aTimezoneBroadcastRecalculatesTodayInTheNewZone() =
        runTest {
            var zone = ZoneId.of("UTC")
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val ticker =
                DayTicker(
                    context,
                    MutableTestClock(Instant.parse("2026-12-21T00:30:00Z")),
                    StandardTestDispatcher(testScheduler),
                    ScheduleZoneProvider { zone },
                    ScheduleResumeEvents { {} },
                )

            ticker.today.test {
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 21))
                zone = ZoneId.of("America/Los_Angeles")
                context.sendBroadcast(Intent(Intent.ACTION_TIMEZONE_CHANGED).setPackage(context.packageName))
                runCurrent()
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 20))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun timeAndDateBroadcastsEachReemitEvenWhenTheLocalDayIsUnchanged() =
        runTest {
            val context = ApplicationProvider.getApplicationContext<android.content.Context>()
            val ticker =
                ticker(
                    MutableTestClock(Instant.parse("2026-12-21T00:30:00Z")),
                    StandardTestDispatcher(testScheduler),
                ) { ZoneId.of("UTC") }

            ticker.today.test {
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 21))
                listOf(Intent.ACTION_TIME_CHANGED, Intent.ACTION_DATE_CHANGED).forEach {
                    context.sendBroadcast(Intent(it).setPackage(context.packageName))
                    runCurrent()
                    assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 21))
                }
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun resumingRecalculatesTodayAfterTheClockMovedWhileTheAppWasPaused() =
        runTest {
            val clock = MutableTestClock(Instant.parse("2026-12-20T23:30:00Z"))
            val resumes = FakeScheduleResumeEvents()
            val ticker =
                DayTicker(
                    ApplicationProvider.getApplicationContext(),
                    clock,
                    StandardTestDispatcher(testScheduler),
                    ScheduleZoneProvider { ZoneId.of("UTC") },
                    resumes,
                )

            ticker.today.test {
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 20))
                clock.now = Instant.parse("2026-12-21T00:30:00Z")
                resumes.resume()
                runCurrent()
                assertThat(awaitItem().date).isEqualTo(LocalDate.of(2026, 12, 21))
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun cancellingTheCollectionRemovesTheReceiverAndTheResumeObserver() =
        runTest {
            val app = ApplicationProvider.getApplicationContext<Application>()
            var observers = 0
            val ticker =
                DayTicker(
                    app,
                    MutableTestClock(Instant.parse("2026-12-21T00:30:00Z")),
                    StandardTestDispatcher(testScheduler),
                    ScheduleZoneProvider { ZoneId.of("UTC") },
                    ScheduleResumeEvents {
                        observers++
                        { observers-- }
                    },
                )
            val receiversBefore = shadowOf(app).registeredReceivers.size
            val collection = launch { ticker.today.collect {} }
            runCurrent()
            assertThat(shadowOf(app).registeredReceivers.size).isEqualTo(receiversBefore + 1)
            assertThat(observers).isEqualTo(1)

            collection.cancel()
            runCurrent()

            assertThat(collection.isCompleted).isEqualTo(true)
            assertThat(shadowOf(app).registeredReceivers.size).isEqualTo(receiversBefore)
            assertThat(observers).isEqualTo(0)
        }

    /** As when a collection outlives the context it was registered with, which Robolectric clears after each test. */
    @Test
    fun cancellingAfterTheSystemDroppedTheReceiverDoesNotFail() =
        runTest {
            val app = ApplicationProvider.getApplicationContext<Application>()
            val ticker =
                ticker(MutableTestClock(Instant.parse("2026-12-21T00:30:00Z")), StandardTestDispatcher(testScheduler)) {
                    ZoneId.of("UTC")
                }
            val receiversBefore = shadowOf(app).registeredReceivers.map { it.broadcastReceiver }.toSet()
            val failures = mutableListOf<Throwable>()
            val scope =
                CoroutineScope(
                    SupervisorJob() + StandardTestDispatcher(testScheduler) +
                        CoroutineExceptionHandler { _, failure -> failures += failure },
                )
            val collection = scope.launch { ticker.today.collect {} }
            runCurrent()
            shadowOf(app)
                .registeredReceivers
                .map { it.broadcastReceiver }
                .filterNot { it in receiversBefore }
                .forEach(app::unregisterReceiver)

            collection.cancel()
            runCurrent()

            assertThat(collection.isCompleted).isEqualTo(true)
            assertThat(failures).isEmpty()
        }

    private fun ticker(
        clock: Clock,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        zone: () -> ZoneId,
    ) = DayTicker(
        ApplicationProvider.getApplicationContext(),
        clock,
        dispatcher,
        ScheduleZoneProvider(zone),
        ScheduleResumeEvents { {} },
    )

    private class FakeScheduleResumeEvents : ScheduleResumeEvents {
        private var onResume: (() -> Unit)? = null

        override fun observe(onResume: () -> Unit): () -> Unit {
            this.onResume = onResume
            return { this.onResume = null }
        }

        fun resume() {
            onResume?.invoke()
        }
    }

    private class MutableTestClock(
        var now: Instant,
    ) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = now
    }
}
