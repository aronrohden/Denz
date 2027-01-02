package dk.rohden.denz.data.progress

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.progress.FunTotals
import dk.rohden.denz.domain.progress.Highlights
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
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    /** What highlights are picked from; null while not all of it is read. */
    val lately: Lately? = Lately(LocalDate.ofEpochDay(0)),
    /** Null while not every workout is read. */
    val totals: FunTotals? = FunTotals(),
)

/** What was trained in the recent days of [Highlights.window]. */
data class Lately(
    val today: LocalDate,
    /** By workout id. */
    val workoutDates: Map<String, LocalDate> = emptyMap(),
    /** The name is null when the exercise is not known on this device. */
    val names: Map<RecordKey, String?> = emptyMap(),
)

/** An exercise and option that was trained lately. */
data class RecentExercise(
    val key: RecordKey,
    /** Null when the exercise is not known on this device. */
    val name: String?,
    val lastTrained: LocalDate,
)

/** Every exercise and option with a history. */
data class TrainedHistory(
    /** The most recently trained first. */
    val exercises: List<TrainedExercise>,
    /** False while older workouts are still being read, which only adds rows at the end. */
    val complete: Boolean,
)

/** An exercise and option with what it is searched and filtered by. */
data class TrainedExercise(
    val key: RecordKey,
    /** Null when the exercise is not known on this device. */
    val name: String?,
    val lastTrained: LocalDate,
    val nameParts: List<String> = emptyList(),
    val alternateNames: List<String> = emptyList(),
    val muscles: List<MuscleRef> = emptyList(),
    val equipment: EquipmentRef? = null,
)

data class EquipmentRef(
    val id: String,
    val name: String,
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
            val today: LocalDate,
            /** Null while not all of them are read. */
            val lately: List<WorkoutAggregate>?,
            /** Every workout, null while not all of them are read. */
            val all: List<WorkoutAggregate>?,
            val firstDayOfWeek: DayOfWeek,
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
                    day.date,
                    highlighted(snapshot, day.date),
                    snapshot.workouts.takeIf { snapshot.complete },
                    firstDay,
                )
            }.filterNotNull()
                .distinctUntilChanged()
                .flatMapLatest(::withTags)
                .flowOn(dispatcher)

        /** Emits as soon as the newest workouts are read, and again as older ones and changes are. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observeHistory(): Flow<TrainedHistory> =
            store.snapshots
                .map { trained(it) to it.complete }
                .filter { (trained, complete) -> complete || trained.isNotEmpty() }
                .distinctUntilChanged()
                .flatMapLatest { (trained, complete) ->
                    exercises
                        .observeByIds(trained.mapTo(mutableSetOf()) { it.key.exerciseId })
                        .map { TrainedHistory(history(trained, it), complete) }
                }.distinctUntilChanged()
                .flowOn(dispatcher)

        private fun trainedLately(snapshot: AggregateSnapshot): List<Trained>? =
            trained(snapshot, RECENT_LIMIT).takeIf { snapshot.complete || it.size >= RECENT_LIMIT }

        private fun highlighted(
            snapshot: AggregateSnapshot,
            today: LocalDate,
        ): List<WorkoutAggregate>? {
            val window = Highlights.window(today)
            if (!snapshot.covers(checkNotNull(window.start))) return null
            return snapshot.workouts.filter { it.localDate in window }
        }

        // Each key with its last workout, as far as the workouts are read without a gap. Every key of the workout that
        // reaches [enough] is included, so that names can break ties among them.
        private fun trained(
            snapshot: AggregateSnapshot,
            enough: Int = Int.MAX_VALUE,
        ): List<Trained> {
            val trained = mutableMapOf<RecordKey, Trained>()
            for (workout in snapshot.workouts) {
                if (!snapshot.covers(workout.localDate) || trained.size >= enough) break
                workout.keys.forEach {
                    if (it !in trained) trained[it] = Trained(it, workout.startedAt, workout.localDate)
                }
            }
            return trained.values.toList()
        }

        private fun withTags(week: Week): Flow<ProgressData> {
            val exerciseIds = week.workouts.flatMapTo(mutableSetOf()) { it.perExercise.keys }
            week.recent?.forEach { exerciseIds += it.key.exerciseId }
            week.lately?.forEach { workout -> workout.keys.forEach { exerciseIds += it.exerciseId } }
            return combine(exercises.observeByIds(exerciseIds), bodyweight.observeLookup()) { library, lookup ->
                ProgressData(
                    hasWorkouts = week.hasWorkouts,
                    weekWorkouts = week.workouts.size,
                    weekMuscles =
                        MuscleTotals.of(week.workouts, library.associate { it.id to it.muscleRefs() }) {
                            lookup.asOf(it.startedAt, it.zone)
                        },
                    recent = week.recent?.let { named(it, library) },
                    lately = week.lately?.let { lately(week.today, it, library) },
                    totals =
                        week.all?.let { all ->
                            FunTotals.of(all, week.today, week.firstDayOfWeek) {
                                lookup.asOf(it.startedAt, it.zone)
                            }
                        },
                )
            }.distinctUntilChanged()
        }

        private fun lately(
            today: LocalDate,
            workouts: List<WorkoutAggregate>,
            library: List<Exercise>,
        ): Lately {
            val byId = library.associateBy { it.id }
            return Lately(
                today,
                workouts.associate { it.id to it.localDate },
                workouts
                    .flatMapTo(mutableSetOf()) { it.keys }
                    .associateWith { byId[it.exerciseId]?.nameWith(it.optionId)?.full },
            )
        }

        private fun named(
            trained: List<Trained>,
            library: List<Exercise>,
        ): List<RecentExercise> {
            val byId = library.associateBy { it.id }
            return newestFirst(trained) { byId[it.exerciseId]?.nameWith(it.optionId)?.full }
                .take(RECENT_LIMIT)
                .map { (trained, name) -> RecentExercise(trained.key, name, trained.date) }
        }

        private fun history(
            trained: List<Trained>,
            library: List<Exercise>,
        ): List<TrainedExercise> {
            val byId = library.associateBy { it.id }
            return newestFirst(trained) { byId[it.exerciseId]?.nameWith(it.optionId)?.full }
                .map { (trained, name) ->
                    val exercise = byId[trained.key.exerciseId]
                    val option = exercise?.options?.firstOrNull { it.id == trained.key.optionId }
                    TrainedExercise(
                        key = trained.key,
                        name = name,
                        lastTrained = trained.date,
                        nameParts = listOfNotNull(name, option?.equipmentName),
                        alternateNames = exercise?.alternateNames.orEmpty(),
                        muscles = exercise?.muscleRefs().orEmpty(),
                        equipment = option?.let { EquipmentRef(it.equipmentId, it.equipmentName) },
                    )
                }
        }

        private fun newestFirst(
            trained: List<Trained>,
            name: (RecordKey) -> String?,
        ): List<Pair<Trained, String?>> =
            trained
                .map { it to name(it.key) }
                .sortedWith(
                    compareByDescending<Pair<Trained, String?>> { it.first.startedAt }.thenBy { it.second.orEmpty() },
                )

        private fun Exercise.muscleRefs() = muscles.map { MuscleRef(it.id, it.name, it.defaultKey) }
    }
