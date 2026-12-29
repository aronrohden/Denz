package dk.rohden.denz.domain.recovery

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

/** A real instant when timed, or a calendar date when no time is known. */
data class Moment(
    val date: LocalDate,
    val dateTime: ZonedDateTime?,
) : Comparable<Moment> {
    init {
        require(dateTime == null || dateTime.toLocalDate() == date)
    }

    val isTimed: Boolean get() = dateTime != null

    fun elapsedSince(earlier: Moment): Duration =
        if (dateTime != null && earlier.dateTime != null) {
            Duration.between(earlier.dateTime.toInstant(), dateTime.toInstant())
        } else {
            Duration.ofDays(ChronoUnit.DAYS.between(earlier.date, date))
        }

    override fun compareTo(other: Moment): Int {
        val dateOrder = date.compareTo(other.date)
        if (dateOrder != 0) return dateOrder
        return when {
            dateTime == null -> if (other.dateTime == null) 0 else -1
            other.dateTime == null -> 1
            else -> dateTime.compareTo(other.dateTime)
        }
    }

    companion object {
        fun at(
            instant: Instant,
            zone: ZoneId,
        ): Moment = from(ZonedDateTime.ofInstant(instant, zone))

        fun at(
            date: LocalDate,
            time: LocalTime,
            zone: ZoneId,
        ): Moment = from(ZonedDateTime.of(date, time, zone))

        fun dateOnly(date: LocalDate): Moment = Moment(date, null)

        private fun from(dateTime: ZonedDateTime) = Moment(dateTime.toLocalDate(), dateTime)
    }
}
