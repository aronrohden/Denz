package dk.rohden.denz.di

import java.time.Clock
import java.time.Instant
import java.time.ZoneId

/** The system clock in the device's current zone. [Clock.systemDefaultZone] keeps the zone it was created in. */
class DeviceClock : Clock() {
    override fun getZone(): ZoneId = ZoneId.systemDefault()

    override fun withZone(zone: ZoneId): Clock = system(zone)

    override fun instant(): Instant = Instant.now()
}
