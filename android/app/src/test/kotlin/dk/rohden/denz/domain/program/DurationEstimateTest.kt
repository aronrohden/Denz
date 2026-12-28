package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.testing.plannedExercise
import org.junit.Test

class DurationEstimateTest {
    private fun session(
        sets: Int = 3,
        cooldown: Double = 90.0,
        type: TrackingType = TrackingType.Known.REPS_WEIGHT,
        seconds: Double? = null,
        metres: Double? = null,
    ): Session {
        val exercise = plannedExercise("e", cooldown, type)
        val planned =
            List(sets) { PlanSet("s$it", SetKind.Known.WORKING, 8, null, seconds, metres, null, cooldown) }
        return Session("run", null, null, listOf(Block("b", "e", exercise, null, null, null, false, planned)))
    }

    @Test
    fun threeSetsWithTwoRestsTakeFiveMinutes() {
        assertThat(DurationEstimate.minutes(session(cooldown = 90.0))).isEqualTo(5)
    }

    @Test
    fun aRemainderRoundsUp() {
        assertThat(DurationEstimate.minutes(session(cooldown = 100.0))).isEqualTo(6)
    }

    @Test
    fun aSetMoreTakesLonger() {
        assertThat(DurationEstimate.minutes(session(sets = 4))).isEqualTo(8)
    }

    @Test
    fun aTimedSetTakesItsTimeAndADistanceItsPace() {
        val timed = session(sets = 2, cooldown = 0.0, type = TrackingType.Known.DURATION, seconds = 600.0)
        val run = session(sets = 1, type = TrackingType.Known.DISTANCE, metres = 5_000.0)

        assertThat(DurationEstimate.minutes(timed)).isEqualTo(20)
        assertThat(DurationEstimate.minutes(run)).isEqualTo(50)
    }

    @Test
    fun aValueOutsideTheRulesCountsAsEmpty() {
        val timed = session(sets = 2, cooldown = -5.0, type = TrackingType.Known.DURATION, seconds = 1e9)

        assertThat(DurationEstimate.minutes(timed)).isEqualTo(2)
    }

    @Test
    fun aSessionWithoutSetsHasNoEstimate() {
        assertThat(DurationEstimate.minutes(Session("run", null, null, emptyList()))).isNull()
    }

    @Test
    fun aStoredCooldownOutsideTheRulesLeavesTheCooldownOfTheExercise() {
        val session = session(cooldown = 90.0)
        val block = session.blocks.single()
        val sets = block.sets.map { it.copy(cooldownSeconds = 10_000.0, effectiveCooldownSeconds = 10_000.0) }

        assertThat(DurationEstimate.minutes(session.copy(blocks = listOf(block.copy(sets = sets))))).isEqualTo(5)
    }
}
