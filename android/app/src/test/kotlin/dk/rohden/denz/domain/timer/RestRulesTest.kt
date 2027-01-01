package dk.rohden.denz.domain.timer

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SnapshotExercise
import dk.rohden.denz.domain.workout.SnapshotSet
import dk.rohden.denz.domain.workout.WorkoutEvent
import org.junit.Test
import java.time.Instant

class RestRulesTest {
    private val chest = ExerciseRestInfo(90.0, setOf("chest", "triceps"))

    private fun decide(
        setCooldown: Double?,
        info: Map<String, ExerciseRestInfo>,
        nextExercise: String = "press",
        current: String? = if (nextExercise == "press") "press-entry" else "next-entry",
    ): RestDecision {
        fun entry(
            exercise: String,
            vararg sets: String,
        ) = SnapshotExercise(
            "$exercise-entry".takeIf { exercise == "press" } ?: "next-entry",
            exercise,
            null,
            ExerciseStatus.CURRENT,
            sets.map { SnapshotSet(it, SET_KIND, SET_STATUS, null) },
        )
        val exercises =
            listOfNotNull(
                entry("press", "done", "open"),
                entry(nextExercise, "other").takeIf { nextExercise != "press" },
            )
        val after =
            ActiveWorkoutSnapshot("workout", "Push", Instant.EPOCH, current, null, exercises)
        return RestRules.decide(
            WorkoutEvent.SetCompleted("done", "press", setCooldown, Instant.EPOCH),
            after,
            info,
        )
    }

    @Test
    fun theSetsCooldownCountsBeforeTheExercisesDefaultAndNinetySeconds() {
        assertThat(RestRules.duration(180.0, 90.0)).isEqualTo(180)
        assertThat(RestRules.duration(null, 120.0)).isEqualTo(120)
        assertThat(RestRules.duration(null, null)).isEqualTo(90)
    }

    @Test
    fun theDurationIsRoundedAndKeptBetweenZeroAndTenMinutes() {
        assertThat(RestRules.duration(44.6, null)).isEqualTo(45)
        assertThat(RestRules.duration(-5.0, null)).isEqualTo(0)
        assertThat(RestRules.duration(3_600.0, null)).isEqualTo(600)
    }

    @Test
    fun primarySecondaryAndTertiaryTagsAllShare() {
        assertThat(RestRules.sharesMuscle(setOf("chest", "shoulders", "triceps"), setOf("triceps"))).isTrue()
        assertThat(RestRules.sharesMuscle(setOf("chest"), setOf("quads", "chest"))).isTrue()
        assertThat(RestRules.sharesMuscle(setOf("chest", "triceps"), setOf("quads", "glutes"))).isFalse()
        assertThat(RestRules.sharesMuscle(setOf("chest"), emptySet())).isFalse()
        assertThat(RestRules.sharesMuscle(emptySet(), emptySet())).isFalse()
    }

    @Test
    fun restStartsWithinAnExerciseEvenWithoutTags() {
        assertThat(decide(60.0, emptyMap())).isEqualTo(RestDecision.Start(60))
    }

    @Test
    fun aSetWithoutCooldownUsesTheExercisesDefaultAndElseNinetySeconds() {
        assertThat(decide(null, mapOf("press" to ExerciseRestInfo(120.0, emptySet())))).isEqualTo(
            RestDecision.Start(120),
        )
        assertThat(decide(null, emptyMap())).isEqualTo(RestDecision.Start(90))
    }

    @Test
    fun betweenExercisesRestNeedsASharedMuscle() {
        val shared = mapOf("press" to chest, "incline" to ExerciseRestInfo(90.0, setOf("chest")))
        val apart = mapOf("press" to chest, "squat" to ExerciseRestInfo(90.0, setOf("quads")))

        assertThat(decide(75.0, shared, "incline")).isEqualTo(RestDecision.Start(75))
        assertThat(decide(75.0, apart, "squat")).isEqualTo(RestDecision.None)
        assertThat(decide(75.0, mapOf("press" to chest), "unknown")).isEqualTo(RestDecision.None)
    }

    @Test
    fun noRestWithoutACurrentExerciseOrForZeroSeconds() {
        assertThat(decide(90.0, mapOf("press" to chest), current = null)).isEqualTo(RestDecision.None)
        assertThat(decide(0.0, mapOf("press" to chest))).isEqualTo(RestDecision.None)
    }

    private companion object {
        val SET_KIND = dk.rohden.denz.domain.program.SetKind.Known.WORKING
        val SET_STATUS = dk.rohden.denz.domain.workout.SetStatus.Known.PENDING
    }
}
