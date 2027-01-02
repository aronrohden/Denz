package dk.rohden.denz.progress.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.Lately
import dk.rohden.denz.data.progress.MilestoneMark
import dk.rohden.denz.data.progress.MilestoneStore
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.progress.RecentAchievement
import dk.rohden.denz.data.progress.RecentAchievementsSource
import dk.rohden.denz.data.records.RecordsRepository
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.Highlight
import dk.rohden.denz.domain.progress.Highlights
import dk.rohden.denz.domain.progress.MilestoneKind
import dk.rohden.denz.domain.progress.ProgressLink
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
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningReduce
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

private const val STOP_MILLIS = 5_000L

private data class Records(
    val timelines: Map<RecordKey, RecordTimeline>,
    val failed: Boolean = false,
)

@HiltViewModel
class ProgressViewModel internal constructor(
    data: (Flow<DayOfWeek>) -> Flow<ProgressData>,
    units: Flow<UnitDefaults>,
    timelines: (Set<RecordKey>) -> Flow<Map<RecordKey, RecordTimeline>>,
    schedule: Flow<ScheduleSnapshot>,
    performedIn: (WeekWindow) -> Flow<List<Performed>>,
    achievementsSince: (LocalDate) -> Flow<List<RecentAchievement>>,
    private val milestones: MilestoneStore,
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        repository: ProgressRepository,
        records: RecordsRepository,
        preferences: UserPreferencesRepository,
        schedules: ScheduleSource,
        workoutLogging: WorkoutLoggingBridge,
        achievements: RecentAchievementsSource,
        milestones: MilestoneStore,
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
        achievements::observeSince,
        milestones,
        dispatcher.limitedParallelism(1),
    )

    private val firstDayOfWeek = MutableStateFlow<DayOfWeek?>(null)
    private val slots = MutableStateFlow(ProgressSlots())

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
            // Totals stay while newly arrived workouts are read.
            .runningReduce { shown, data -> if (data.totals == null) data.copy(totals = shown.totals) else data }
            .flowOn(computation)
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(), replay = 1)

    /** Records what the totals reach, which only complete totals can tell, and then follows what is remembered. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val marks: Flow<Map<MilestoneKind, MilestoneMark>> =
        progress
            .mapNotNull { data -> data.totals?.let(::reachedMilestones) }
            .distinctUntilChanged()
            .flatMapLatest { reached ->
                flow {
                    milestones.record(reached)
                    emitAll(milestones.observe())
                }
            }

    private val funState: Flow<SectionState<SectionModel>> =
        combine(progress, units, marks, ::funSection)
            .catch { emit(SectionState.Hidden) }
            .onStart { emit(SectionState.Pending) }

    /** The records of the recently trained, null until the first are worked out. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private val records: Flow<Records?> =
        progress
            // Both at once, so that highlights are not first picked from only some of their records.
            .mapNotNull { data ->
                val recent = data.recent ?: return@mapNotNull null
                val lately = data.lately ?: return@mapNotNull null
                recent.mapTo(mutableSetOf()) { it.key } + lately.names.keys
            }.distinctUntilChanged()
            .flatMapLatest(timelines)
            .map { Records(it) }
            .catch { emit(Records(emptyMap(), failed = true)) }
            .map<Records, Records?> { it }
            .onStart { emit(null) }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val achievements: Flow<List<RecentAchievement>> =
        progress
            .mapNotNull { data -> data.lately?.today }
            .distinctUntilChanged()
            .flatMapLatest { achievementsSince(checkNotNull(Highlights.window(it).start)) }
            .catch { emit(emptyList()) }

    private val highlighted = combine(records, achievements) { records, achievements -> records to achievements }

    @OptIn(ExperimentalCoroutinesApi::class)
    private val slotStates: Flow<Map<ProgressSection, SectionState<SectionModel>>> =
        slots.flatMapLatest { provided ->
            combine(
                slotState(ProgressSection.GOALS, provided),
                slotState(ProgressSection.BODY, provided),
                slotState(ProgressSection.ACHIEVEMENTS, provided),
            ) { goals, body, achievements ->
                mapOf(
                    ProgressSection.GOALS to goals,
                    ProgressSection.BODY to body,
                    ProgressSection.ACHIEVEMENTS to achievements,
                )
            }
        }

    /** The sections that do not depend on the week's data. */
    private val independent = combine(funState, slotStates) { totals, slots -> slots + (ProgressSection.FUN to totals) }

    val uiState: StateFlow<ProgressUiState> =
        combine(progress, units, consistency, highlighted, independent, ::state)
            .distinctUntilChanged()
            .flowOn(computation)
            .conflate()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), ProgressUiState())

    /** The week starts as the region says, which the screen knows. */
    fun useFirstDayOfWeek(day: DayOfWeek) {
        firstDayOfWeek.value = day
    }

    fun useSlots(provided: ProgressSlots) {
        slots.value = provided
    }

    fun dismissMilestone(card: MilestoneCardModel) {
        viewModelScope.launch { milestones.dismiss(card.kind, card.index) }
    }

    private fun slotState(
        section: ProgressSection,
        provided: ProgressSlots,
    ): Flow<SectionState<SectionModel>> {
        val slot = provided[section] ?: return flowOf(SectionState.Hidden)
        return slot.isShown
            .map { if (it) SectionState.Ready(SlotModel(section)) else SectionState.Hidden }
            .catch { emit(SectionState.Hidden) }
            .onStart { emit(SectionState.Pending) }
    }

    private fun state(
        data: ProgressData,
        units: UnitDefaults,
        consistency: Consistency?,
        highlighted: Pair<Records?, List<RecentAchievement>>,
        others: Map<ProgressSection, SectionState<SectionModel>>,
    ): ProgressUiState {
        val (records, achievements) = highlighted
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
            return ProgressUiState(
                ProgressUiState.sections(strip, slots = others - ProgressSection.FUN),
                firstUse = true,
            )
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
            ProgressUiState.sections(
                SectionState.Ready(week),
                trends(data, units, records?.timelines),
                highlights(data.lately, units, records, achievements),
                others,
            ),
        )
    }

    private fun highlights(
        lately: Lately?,
        units: UnitDefaults,
        records: Records?,
        achievements: List<RecentAchievement>,
    ): SectionState<SectionModel> {
        // Without anything trained lately there are no records to wait for.
        if (lately == null || (records == null && lately.names.isNotEmpty())) return SectionState.Pending
        val entries =
            Highlights
                .select(records?.timelines.orEmpty().values, lately.workoutDates, lately.today, achievements)
                .map { entry(it, lately) }
        // Records that cannot be read are not the same as none.
        return if (entries.isEmpty() && records?.failed == true) {
            SectionState.Hidden
        } else {
            SectionState.Ready(HighlightsModel(entries, units))
        }
    }

    private fun entry(
        highlight: Highlight<RecentAchievement>,
        lately: Lately,
    ): HighlightEntry =
        when (highlight) {
            is Highlight.Achievement -> {
                val earned = highlight.achievement
                HighlightEntry.Achievement(earned.title, earned.achievedAt, earned.link)
            }

            is Highlight.Record -> {
                val source = highlight.event.source
                HighlightEntry.Record(
                    name = lately.names[highlight.key],
                    record = highlight.event.shown(),
                    convention = source.convention,
                    date = highlight.date,
                    link = ProgressLink.Trend(highlight.key, highlight.metric, source.workoutId),
                )
            }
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
