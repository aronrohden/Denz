package dk.rohden.denz.data.progress

import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.workout.BodyweightSource
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.progress.MuscleTotals
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.progress.WorkoutAggregate
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import java.time.DayOfWeek
import javax.inject.Inject

data class ProgressData(
    /** Whether any workout was ever finished. */
    val hasWorkouts: Boolean,
    val weekWorkouts: Int,
    val weekMuscles: MuscleTotals,
)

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
        )

        /** Emits once this week is read, and again whenever anything it is worked out from changes. */
        @OptIn(ExperimentalCoroutinesApi::class)
        fun observe(firstDayOfWeek: Flow<DayOfWeek>): Flow<ProgressData> =
            combine(store.snapshots, dayTicker.today, firstDayOfWeek) { snapshot, day, firstDay ->
                val window = WeekWindow.of(day.date, firstDay)
                if (!snapshot.covers(window.start)) return@combine null
                Week(snapshot.workouts.isNotEmpty(), snapshot.workouts.filter { it.localDate in window })
            }.filterNotNull()
                .distinctUntilChanged()
                .flatMapLatest(::withTags)
                .flowOn(dispatcher)

        private fun withTags(week: Week): Flow<ProgressData> {
            val exerciseIds = week.workouts.flatMapTo(mutableSetOf()) { it.perExercise.keys }
            return combine(exercises.observeByIds(exerciseIds), bodyweight.observeLookup()) { library, lookup ->
                ProgressData(
                    hasWorkouts = week.hasWorkouts,
                    weekWorkouts = week.workouts.size,
                    weekMuscles =
                        MuscleTotals.of(week.workouts, library.associate { it.id to it.muscleRefs() }) {
                            lookup.asOf(it.startedAt, it.zone)
                        },
                )
            }.distinctUntilChanged()
        }

        private fun Exercise.muscleRefs() = muscles.map { MuscleRef(it.id, it.name, it.defaultKey) }
    }
