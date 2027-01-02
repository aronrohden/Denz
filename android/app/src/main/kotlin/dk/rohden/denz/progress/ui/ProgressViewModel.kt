package dk.rohden.denz.progress.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.VolumeLevels
import dk.rohden.denz.domain.progress.WeekWindow
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.defaultUnitsFor
import dk.rohden.denz.records.ui.shown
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
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import java.time.DayOfWeek
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

private const val STOP_MILLIS = 5_000L

@HiltViewModel
class ProgressViewModel internal constructor(
    data: (Flow<DayOfWeek>) -> Flow<ProgressData>,
    units: Flow<UnitDefaults>,
    timelines: (Set<RecordKey>) -> Flow<Map<RecordKey, RecordTimeline>>,
    schedule: Flow<ScheduleSnapshot>,
    performedIn: (WeekWindow) -> Flow<List<Performed>>,
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        repository: ProgressRepository,
        records: RecordsRepository,
        preferences: UserPreferencesRepository,
        schedules: ScheduleSource,
        workoutLogging: WorkoutLoggingBridge,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(
        repository::observe,
        preferences.observe().map {
            val defaults = defaultUnitsFor(Locale.getDefault().country)
            if (it == null) defaults else UnitDefaults(it.weightUnit, it.distanceUnit)
        },
        records::observeTimelines,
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

    private val progress =
        data(firstDayOfWeek.filterNotNull())
            .flowOn(computation)
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(), replay = 1)

    /** The records of the recently trained, null until the first are worked out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val records: Flow<Map<RecordKey, RecordTimeline>?> =
        progress
            .mapNotNull { data -> data.recent?.mapTo(mutableSetOf()) { it.key } }
            .distinctUntilChanged()
            .flatMapLatest(timelines)
            .catch { emit(emptyMap()) }
            .map<Map<RecordKey, RecordTimeline>, Map<RecordKey, RecordTimeline>?> { it }
            .onStart { emit(null) }

    val uiState: StateFlow<ProgressUiState> =
        combine(progress, units, consistency, records, ::state)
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
        units: UnitDefaults,
        consistency: Consistency?,
        records: Map<RecordKey, RecordTimeline>?,
    ): ProgressUiState {
        val unit = units.weightUnit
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
        return ProgressUiState(
            ProgressUiState.sections(SectionState.Ready(week), trends(data, units, records)),
        )
    }

    private fun trends(
        data: ProgressData,
        units: UnitDefaults,
        records: Map<RecordKey, RecordTimeline>?,
    ): SectionState<SectionModel> {
        val recent = data.recent
        if (recent == null || records == null) return SectionState.Pending
        val rows =
            recent.map { exercise ->
                val current = records[exercise.key]?.current()
                TrendsRow(
                    key = exercise.key,
                    name = exercise.name,
                    record = current?.main?.shown(),
                    convention = current?.setup?.convention ?: WeightConvention.Known.TOTAL_INCL_BAR,
                    lastTrained = exercise.lastTrained,
                )
            }
        return SectionState.Ready(TrendsModel(rows, units))
    }
}
