package dk.rohden.denz.data.schedule

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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

    private fun ticker(
        clock: Clock,
        dispatcher: kotlinx.coroutines.CoroutineDispatcher,
        zone: () -> ZoneId,
    ) = DayTicker(
        ApplicationProvider.getApplicationContext(),
        clock,
        dispatcher,
        ScheduleZoneProvider(zone),
    )

    private class MutableTestClock(
        var now: Instant,
    ) : Clock() {
        override fun getZone(): ZoneId = ZoneId.of("UTC")

        override fun withZone(zone: ZoneId): Clock = this

        override fun instant(): Instant = now
    }
}
