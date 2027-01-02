package dk.rohden.denz.data.progress

import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.progress.TrendSet
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import javax.inject.Inject

/** What a trend of one exercise and option is worked out from. */
data class TrendData(
    /** Null when the exercise is not known on this device. */
    val name: String?,
    /** How the exercise is logged now, or how it was last where it is gone. Null without any of the two. */
    val setup: RecordSetup?,
    val sets: List<TrendSet>,
    val timeline: RecordTimeline,
    val bodyweight: BodyweightLookup,
)

class TrendRepository
    @Inject
    constructor(
        private val reader: ProgressSetReader,
        private val exercises: ExerciseRepository,
        private val records: RecordsRepository,
        private val bodyweight: BodyweightSource,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        /** Emits again whenever the logs, the exercise, its record threshold or the bodyweight changes. */
        fun observeTrend(key: RecordKey): Flow<TrendData> =
            combine(
                reader.observeKeyRows(key.exerciseId, key.optionId),
                exercises.observeByIds(setOf(key.exerciseId)),
                records.observeTimelines(setOf(key)),
                bodyweight.observeLookup(),
            ) { rows, library, timelines, lookup ->
                val sets = rows.map { it.toTrendSet() }
                val timeline = timelines.getValue(key)
                TrendData(
                    name = library.firstOrNull()?.nameWith(key.optionId)?.full,
                    setup =
                        timeline.setup
                            ?: sets.lastOrNull()?.let { RecordSetup(it.set.trackingType, it.set.convention, null) },
                    sets = sets,
                    timeline = timeline,
                    bodyweight = lookup,
                )
            }.flowOn(dispatcher)

        private fun TrendRow.toTrendSet() =
            TrendSet(
                RecordSet(
                    setId = setId,
                    workoutId = workoutId,
                    startedAt = startedAt,
                    completedAt = completedAt,
                    entryPosition = entryPosition,
                    setPosition = setPosition,
                    trackingType = TrackingType.fromCode(trackingType),
                    convention = WeightConvention.fromCode(convention),
                    reps = reps,
                    weightKg = weightKg,
                    durationSeconds = durationSeconds,
                    distanceM = distanceM,
                ),
                SetKind.fromCode(kind),
                zoneId,
            )
    }
