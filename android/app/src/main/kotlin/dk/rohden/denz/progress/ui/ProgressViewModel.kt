package dk.rohden.denz.progress.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.VolumeLevels
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

private const val STOP_MILLIS = 5_000L

@HiltViewModel
class ProgressViewModel internal constructor(
    data: (Flow<DayOfWeek>) -> Flow<ProgressData>,
    weightUnit: Flow<WeightUnit>,
    schedule: Flow<ScheduleSnapshot>,
    performedIn: (WeekWindow) -> Flow<List<Performed>>,
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        repository: ProgressRepository,
        preferences: UserPreferencesRepository,
        schedules: ScheduleSource,
        workoutLogging: WorkoutLoggingBridge,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(
        repository::observe,
        preferences.observe().map { it?.weightUnit ?: defaultUnitsFor(Locale.getDefault().country).weightUnit },
        schedules.observeProjections(),
        { workoutLogging.observePerformedInRange(it.start.toEpochDay(), it.end.toEpochDay() - 1) },
        dispatcher.limitedParallelism(1),
    )

    private val firstDayOfWeek = MutableStateFlow<DayOfWeek?>(null)

    /** Null when the schedule cannot be read, which leaves the rest of the week shown. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val consistency: Flow<Consistency?> =
        combine(schedule, firstDayOfWeek.filterNotNull()) { snapshot, firstDay ->
            snapshot.projections to WeekWindow.of(snapshot.today.date, firstDay)
        }.flatMapLatest { (projections, week) ->
            performedIn(week).map<List<Performed>, Consistency?> { Consistency.of(projections, week, it) }
        }.catch { emit(null) }

    val uiState: StateFlow<ProgressUiState> =
        combine(data(firstDayOfWeek.filterNotNull()), weightUnit, consistency, ::state)
            .distinctUntilChanged()
            .flowOn(computation)
            .conflate()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), ProgressUiState())

    /** The week starts as the region says, which the screen knows. */
    fun useFirstDayOfWeek(day: DayOfWeek) {
        firstDayOfWeek.value = day
    }

    private fun state(
        data: ProgressData,
        unit: WeightUnit,
        consistency: Consistency?,
    ): ProgressUiState {
        // The first use message stands in for the section until there is something to show.
        if (!data.hasWorkouts) {
            val planned = consistency is Consistency.Sessions && consistency.planned > 0
            val strip =
                if (planned) {
                    SectionState.Ready(
                        ThisWeekModel(emptyList(), 0, false, unit, consistency, showsVolume = false),
                    )
                } else {
                    SectionState.Hidden
                }
            return ProgressUiState(ProgressUiState.sections(strip), firstUse = true)
        }
        val levels = VolumeLevels.of(data.weekMuscles.muscles)
        val rows =
            data.weekMuscles.muscles.map {
                MuscleRow(
                    groupId = it.muscle.id,
                    name = it.muscle.name,
                    defaultKey = it.muscle.defaultKey,
                    volumeKg = it.volumeKg,
                    sets = it.sets,
                    level = levels[it.muscle.id] ?: Emphasis.NONE,
                )
            }
        val week =
            ThisWeekModel(rows, data.weekWorkouts, data.weekMuscles.needsBodyweight, unit, consistency)
        return ProgressUiState(ProgressUiState.sections(SectionState.Ready(week)))
    }
}
