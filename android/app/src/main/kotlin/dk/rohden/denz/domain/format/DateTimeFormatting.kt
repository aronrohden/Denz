package dk.rohden.denz.domain.format

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun formatDate(
    instant: Instant,
    zone: ZoneId,
    pattern: String,
    locale: Locale,
): String = formatWithPattern(instant, zone, pattern, locale)

fun formatTime(
    instant: Instant,
    zone: ZoneId,
    pattern: String,
    locale: Locale,
): String = formatWithPattern(instant, zone, pattern, locale)

private fun formatWithPattern(
    instant: Instant,
    zone: ZoneId,
    pattern: String,
    locale: Locale,
): String = DateTimeFormatter.ofPattern(pattern, locale).withZone(zone).format(instant)
