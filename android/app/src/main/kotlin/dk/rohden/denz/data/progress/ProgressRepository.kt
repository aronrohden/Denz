package dk.rohden.denz.data.progress

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.progress.WorkoutAggregate
import dk.rohden.denz.domain.records.RecordKey
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject

data class ProgressData(
    /** Whether any workout was ever finished. */
    val hasWorkouts: Boolean,
    val weekWorkouts: Int,
    val weekMuscles: MuscleTotals,
    /** The most recently trained first; null while not enough is read to tell. */
    val recent: List<RecentExercise>? = emptyList(),
)

/** An exercise and option that was trained lately. */
data class RecentExercise(
    val key: RecordKey,
    /** Null when the exercise is not known on this device. */
    val name: String?,
    val lastTrained: LocalDate,
)

private const val RECENT_LIMIT = 5

class ProgressRepository
    @Inject
    constructor(
        private val store: WorkoutAggregateStore,
        private val exercises: ExerciseRepository,
        private val bodyweight: BodyweightSource,
        private val dayTicker: DayTicker,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        private data class Week(
            val hasWorkouts: Boolean,
            val workouts: List<WorkoutAggregate>,
            val recent: List<Trained>?,
        )

        private data class Trained(
            val key: RecordKey,
            val startedAt: Instant,
            val date: LocalDate,
        )

        /** Emits once this week is read, and again whenever anything it is worked out from changes. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(firstDayOfWeek: Flow<DayOfWeek>): Flow<ProgressData> =
            combine(store.snapshots, dayTicker.today, firstDayOfWeek) { snapshot, day, firstDay ->
                val window = WeekWindow.of(day.date, firstDay)
                if (!snapshot.covers(window.start)) return@combine null
                Week(
                    snapshot.workouts.isNotEmpty(),
                    snapshot.workouts.filter { it.localDate in window },
                    trainedLately(snapshot),
                )
            }.filterNotNull()
                .distinctUntilChanged()
                .flatMapLatest(::withTags)
                .flowOn(dispatcher)

        // Every key of the workouts that hold the most recent ones, so that names can break ties among them.
        private fun trainedLately(snapshot: AggregateSnapshot): List<Trained>? {
            val trained = mutableMapOf<RecordKey, Trained>()
            for (workout in snapshot.workouts) {
                if (!snapshot.covers(workout.localDate) || trained.size >= RECENT_LIMIT) break
                workout.keys.forEach { trained.getOrPut(it) { Trained(it, workout.startedAt, workout.localDate) } }
            }
            return trained.values.toList().takeIf { snapshot.complete || it.size >= RECENT_LIMIT }
        }

        private fun withTags(week: Week): Flow<ProgressData> {
            val exerciseIds = week.workouts.flatMapTo(mutableSetOf()) { it.perExercise.keys }
            week.recent?.forEach { exerciseIds += it.key.exerciseId }
            return combine(exercises.observeByIds(exerciseIds), bodyweight.observeLookup()) { library, lookup ->
                ProgressData(
                    hasWorkouts = week.hasWorkouts,
                    weekWorkouts = week.workouts.size,
                    weekMuscles =
                        MuscleTotals.of(week.workouts, library.associate { it.id to it.muscleRefs() }) {
                            lookup.asOf(it.startedAt, it.zone)
                        },
                    recent = week.recent?.let { named(it, library) },
                )
            }.distinctUntilChanged()
        }

        private fun named(
            trained: List<Trained>,
            library: List<Exercise>,
        ): List<RecentExercise> {
            val byId = library.associateBy { it.id }
            return trained
                .map { it to byId[it.key.exerciseId]?.nameWith(it.key.optionId)?.full }
                .sortedWith(
                    compareByDescending<Pair<Trained, String?>> { it.first.startedAt }.thenBy { it.second.orEmpty() },
                ).take(RECENT_LIMIT)
                .map { (trained, name) -> RecentExercise(trained.key, name, trained.date) }
        }

        private fun Exercise.muscleRefs() = muscles.map { MuscleRef(it.id, it.name, it.defaultKey) }
    }
