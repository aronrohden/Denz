package dk.rohden.denz.domain.progress

import dk.rohden.denz.domain.exercise.LoadRules
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.domain.workout.WorkoutRules
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** One completed set of a finished workout with the copies that keep its meaning. */
data class CompletedSet(
    val exerciseId: String,
    val optionId: String?,
    val trackingType: TrackingType,
    val convention: WeightConvention,
    val kind: SetKind,
    val values: SetValues,
)

/** What one exercise of a workout adds up to. [fixedVolumeKg] is the volume that needs no bodyweight. */
data class ExerciseWork(
    val sets: Int = 0,
    val workingSets: Int = 0,
    val fixedVolumeKg: Double = 0.0,
    val distanceM: Double = 0.0,
)

/** A set whose load depends on the bodyweight in effect when the workout started. */
data class BodyweightSet(
    val exerciseId: String,
    val convention: WeightConvention.Known,
    val reps: Int,
    val enteredKg: Double,
)

data class WorkoutAggregate(
    val id: String,
    val startedAt: Instant,
    val zone: ZoneId,
    /** The exercises and options with at least one working set. */
    val keys: Set<RecordKey>,
    val perExercise: Map<String, ExerciseWork>,
    val bodyweightSets: List<BodyweightSet>,
) {
    /** The date in the zone the workout was logged in, so that travel never moves it. */
    val localDate: LocalDate = startedAt.atZone(zone).toLocalDate()

    val distanceM: Double get() = perExercise.values.sumOf { it.distanceM }

    /** The volume of each exercise, by the rules of [dk.rohden.denz.domain.workout.VolumeRules]. */
    fun volumeByExercise(bodyweight: Double?): Map<String, Volume> {
        val volumes = perExercise.mapValuesTo(mutableMapOf()) { Volume(it.value.fixedVolumeKg) }
        bodyweightSets.forEach { set ->
            val volume = volumes[set.exerciseId] ?: Volume()
            val load = LoadRules.load(set.convention, set.enteredKg, bodyweight)
            volumes[set.exerciseId] =
                if (load == null) {
                    volume.copy(bodyweightReps = volume.bodyweightReps + set.reps)
                } else {
                    volume.copy(kilograms = volume.kilograms + set.reps * load.coerceAtLeast(0.0))
                }
        }
        return volumes
    }

    fun volume(bodyweight: Double?): Volume =
        volumeByExercise(bodyweight).values.fold(Volume()) { total, volume ->
            Volume(total.kilograms + volume.kilograms, total.bodyweightReps + volume.bodyweightReps)
        }

    companion object {
        /** Sets with values outside what a set can hold are left out. An unknown [zoneId] is read as UTC. */
        fun of(
            id: String,
            startedAt: Instant,
            zoneId: String,
            sets: List<CompletedSet>,
        ): WorkoutAggregate {
            val keys = mutableSetOf<RecordKey>()
            val work = mutableMapOf<String, ExerciseWork>()
            val bodyweightSets = mutableListOf<BodyweightSet>()
            sets.filter { WorkoutRules.isValid(it.values) }.forEach { set ->
                val working = set.kind != SetKind.Known.WARMUP
                if (working) keys += RecordKey(set.exerciseId, set.optionId)
                var volume = 0.0
                volumeSet(set)?.let { loaded ->
                    val load = LoadRules.load(loaded.convention, loaded.enteredKg, null)
                    if (load == null) {
                        bodyweightSets += loaded
                    } else {
                        volume = loaded.reps * load.coerceAtLeast(0.0)
                    }
                }
                val so = work[set.exerciseId] ?: ExerciseWork()
                val measuresDistance = (set.trackingType as? TrackingType.Known)?.metrics?.distance == true
                work[set.exerciseId] =
                    ExerciseWork(
                        sets = so.sets + 1,
                        workingSets = so.workingSets + if (working) 1 else 0,
                        fixedVolumeKg = so.fixedVolumeKg + volume,
                        distanceM = so.distanceM + (set.values.distanceM?.takeIf { measuresDistance } ?: 0.0),
                    )
            }
            return WorkoutAggregate(id, startedAt, zoneOf(zoneId), keys, work, bodyweightSets)
        }

        // The set as it counts towards volume, or null when it has none.
        private fun volumeSet(set: CompletedSet): BodyweightSet? {
            val convention = set.convention as? WeightConvention.Known
            val reps = set.values.reps
            if (set.trackingType != TrackingType.Known.REPS_WEIGHT || convention == null || reps == null) return null
            val entered = if (LoadRules.weightEntered(convention)) set.values.weightKg else 0.0
            return entered?.let { BodyweightSet(set.exerciseId, convention, reps, it) }
        }

        private fun zoneOf(zoneId: String): ZoneId =
            try {
                ZoneId.of(zoneId)
            } catch (ignored: DateTimeException) {
                ZoneOffset.UTC
            }
    }
}
