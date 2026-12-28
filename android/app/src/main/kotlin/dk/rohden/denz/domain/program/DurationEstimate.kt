package dk.rohden.denz.domain.program

import dk.rohden.denz.domain.exercise.TrackingType
import kotlin.math.ceil

private const val SECONDS_PER_SET = 40.0

// 10 minutes per kilometre.
private const val SECONDS_PER_METRE = 0.6
private const val SECONDS_PER_MINUTE = 60

/** How long a session is expected to take, from its sets. A stored value outside the rules counts as empty. */
object DurationEstimate {
    /** Rounded up to whole minutes, or null for a session without sets. */
    fun minutes(session: Session): Int? {
        val sets = session.blocks.flatMap { block -> block.sets.map { block to it } }
        if (sets.isEmpty()) return null
        val work = sets.sumOf { (block, set) -> seconds(block.exercise?.trackingType, set) }
        val rest =
            sets.dropLast(1).sumOf { (block, set) ->
                set.effectiveCooldownSeconds?.takeIf(::isStoredCooldown)
                    ?: block.exercise?.cooldownSeconds?.takeIf(::isStoredCooldown)
                    ?: 0.0
            }
        return ceil((work + rest) / SECONDS_PER_MINUTE).toInt()
    }

    private fun seconds(
        trackingType: TrackingType?,
        set: PlanSet,
    ): Double {
        val metrics = (trackingType as? TrackingType.Known)?.metrics
        val target =
            when {
                metrics == null || metrics.reps -> null
                metrics.time -> set.durationSeconds?.takeIf(::isStoredTime)
                else -> set.distanceM?.takeIf(::isStoredDistance)?.times(SECONDS_PER_METRE)
            }
        return target ?: SECONDS_PER_SET
    }
}
