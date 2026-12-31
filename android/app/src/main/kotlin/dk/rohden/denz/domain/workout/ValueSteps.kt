package dk.rohden.denz.domain.workout

import dk.rohden.denz.domain.gym.WEIGHT_TOLERANCE_KG
import dk.rohden.denz.domain.gym.WeightProfile
import dk.rohden.denz.domain.program.DISTANCE_FRACTION_DIGITS
import dk.rohden.denz.domain.program.MIN_DISTANCE
import dk.rohden.denz.domain.program.REPS
import dk.rohden.denz.domain.program.SET_TIME_SECONDS
import dk.rohden.denz.domain.program.maxDistance
import dk.rohden.denz.domain.program.maxWeight
import dk.rohden.denz.domain.units.UnitDefaults
import java.math.BigDecimal
import java.math.RoundingMode

private val REPS_STEP = BigDecimal.ONE
private val SECONDS_STEP = BigDecimal.valueOf(5)
private val DISTANCE_STEP = BigDecimal("0.1")

/** What − and + of a value give, in canonical units. Null where that button has nothing to move to. */
data class Steps(
    val down: Double?,
    val up: Double?,
)

object ValueSteps {
    /** Null where the value has no buttons: a weight without gym or equipment steps is only typed. */
    fun of(
        field: SetField,
        value: Double?,
        profile: WeightProfile?,
        units: UnitDefaults,
    ): Steps? =
        when (field) {
            SetField.REPS -> {
                stepped(value?.toBigDecimal(), REPS_STEP, REPS.first.toBigDecimal(), REPS.last.toBigDecimal())
            }

            SetField.WEIGHT -> {
                profile
                    ?.takeUnless { it == WeightProfile.Free }
                    ?.let { weightSteps(value, it, units) }
            }

            SetField.DURATION -> {
                stepped(
                    value?.toBigDecimal(),
                    SECONDS_STEP,
                    SET_TIME_SECONDS.first.toBigDecimal(),
                    SET_TIME_SECONDS.last.toBigDecimal(),
                )
            }

            SetField.DISTANCE -> {
                distanceSteps(value, units)
            }
        }

    private fun weightSteps(
        kilograms: Double?,
        profile: WeightProfile,
        units: UnitDefaults,
    ): Steps {
        val max = units.weightUnit.toCanonical(maxWeight(units.weightUnit).toDouble()) + WEIGHT_TOLERANCE_KG
        val up = if (kilograms == null) profile.availableWeights().firstOrNull() else profile.stepUp(kilograms)
        return Steps(down = kilograms?.let(profile::stepDown), up = up?.takeIf { it <= max })
    }

    // Stepped in the unit that is shown, so that a tenth of a mile stays a tenth.
    private fun distanceSteps(
        metres: Double?,
        units: UnitDefaults,
    ): Steps {
        val unit = units.distanceUnit
        val shown =
            metres?.let {
                unit.fromCanonical(it).toBigDecimal().setScale(DISTANCE_FRACTION_DIGITS, RoundingMode.HALF_UP)
            }
        val steps = stepped(shown, DISTANCE_STEP, MIN_DISTANCE, maxDistance(unit))
        return Steps(steps.down?.let(unit::toCanonical), steps.up?.let(unit::toCanonical))
    }

    /** From nothing, + gives one step. A step past an end of the range stops at that end. */
    private fun stepped(
        value: BigDecimal?,
        step: BigDecimal,
        min: BigDecimal,
        max: BigDecimal,
    ): Steps {
        if (value == null) return Steps(down = null, up = step.toDouble())
        return Steps(
            down = (value - step).max(min).takeIf { it < value }?.toDouble(),
            up = (value + step).min(max).takeIf { it > value }?.toDouble(),
        )
    }
}
