package dk.rohden.denz.domain.exercise

import kotlin.math.roundToInt

private const val SECONDS_PER_HOUR = 3600
private const val HOURS_PER_DAY = 24

/** Whole hours. 0 means that the muscle group needs no recovery time. */
val RECOVERY_HOURS = 0..168

const val DEFAULT_RECOVERY_HOURS = 48

/** Rest after a set, in seconds. */
const val DEFAULT_COOLDOWN_SECONDS = 90.0

enum class RecoveryError {
    OUT_OF_RANGE,
}

fun validateRecoveryHours(hours: Int): RecoveryError? = RecoveryError.OUT_OF_RANGE.takeIf { hours !in RECOVERY_HOURS }

/** The canonical stored form. */
fun recoverySeconds(hours: Int): Double = (hours * SECONDS_PER_HOUR).toDouble()

/** Stored values may come from another device, so they are brought into the range. */
fun recoveryHours(seconds: Double): Int =
    (seconds / SECONDS_PER_HOUR).roundToInt().coerceIn(RECOVERY_HOURS.first, RECOVERY_HOURS.last)

/** How a period of 24 hours or more is shown. */
data class DaysAndHours(
    val days: Int,
    val hours: Int,
)

/** Null below 24 hours, where the period is shown in hours. */
fun daysAndHours(hours: Int): DaysAndHours? =
    if (hours < HOURS_PER_DAY) null else DaysAndHours(hours / HOURS_PER_DAY, hours % HOURS_PER_DAY)
