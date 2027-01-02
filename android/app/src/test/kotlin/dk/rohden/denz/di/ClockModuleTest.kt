package dk.rohden.denz.di

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.After
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone

class ClockModuleTest {
    private val originalZone = TimeZone.getDefault()

    @After
    fun restoreZone() = TimeZone.setDefault(originalZone)

    @Test
    fun theClockFollowsAZoneChangedAfterItWasCreated() {
        TimeZone.setDefault(TimeZone.getTimeZone("GMT-12:00"))
        val clock = ClockModule.provideClock()
        val west = LocalDate.now(clock)

        TimeZone.setDefault(TimeZone.getTimeZone("GMT+14:00"))

        assertThat(clock.zone).isEqualTo(ZoneId.systemDefault())
        // The two zones are 26 hours apart, so their dates always differ.
        assertThat(LocalDate.now(clock) > west).isEqualTo(true)
    }

    @Test
    fun anExplicitZoneStaysWhenTheDeviceZoneChanges() {
        val clock = ClockModule.provideClock().withZone(ZoneOffset.UTC)

        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Tokyo"))

        assertThat(clock.zone).isEqualTo(ZoneOffset.UTC)
    }
}
