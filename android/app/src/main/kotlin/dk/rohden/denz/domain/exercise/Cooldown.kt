package dk.rohden.denz.domain.exercise

import kotlin.math.roundToInt

/** Rest after a set, in seconds. */
val COOLDOWN_SECONDS = 0..600

const val COOLDOWN_STEP_SECONDS = 5

private const val SECONDS_PER_MINUTE = 60
private val MINUTES_AND_SECONDS = Regex("""(\d{1,2}):([0-5]\d)""")

/** Stored values may come from another device, so they are brought into the range. */
fun cooldownSeconds(stored: Double): Int = stored.roundToInt().coerceIn(COOLDOWN_SECONDS)

/** As minutes and seconds, for example "1:30". */
fun cooldownText(seconds: Int): String =
    "${seconds / SECONDS_PER_MINUTE}:${(seconds % SECONDS_PER_MINUTE).toString().padStart(2, '0')}"

/** The seconds of a typed "m:ss", in whole steps, or null when it is something else. */
fun parseCooldown(text: String): Int? {
    val (minutes, seconds) = MINUTES_AND_SECONDS.matchEntire(text.trim())?.destructured ?: return null
    val total = minutes.toInt() * SECONDS_PER_MINUTE + seconds.toInt()
    return (total.toDouble() / COOLDOWN_STEP_SECONDS).roundToInt() * COOLDOWN_STEP_SECONDS
}
