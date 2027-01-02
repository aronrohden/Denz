package dk.rohden.denz.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import javax.inject.Singleton

/** The clock of the e2e and benchmark build types, in place of ClockModule. */
@Module
@InstallIn(SingletonComponent::class)
object FakeClockModule {
    @Provides
    @Singleton
    fun provideClock(): Clock = FakeClock()
}

/** The device's clock, moved by [offsetMillis]: a journey cannot wait for the next day. */
internal class FakeClock(
    private val fixedZone: ZoneId? = null,
) : Clock() {
    override fun getZone(): ZoneId = fixedZone ?: ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = FakeClock(zone)

    override fun instant(): Instant = Instant.now().plusMillis(offsetMillis)

    companion object {
        @Volatile
        var offsetMillis = 0L
    }
}
