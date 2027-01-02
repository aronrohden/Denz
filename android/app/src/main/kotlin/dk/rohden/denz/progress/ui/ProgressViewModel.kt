package dk.rohden.denz.progress.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.ProgressData
import dk.rohden.denz.data.progress.ProgressRepository
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.VolumeLevels
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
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
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        repository: ProgressRepository,
        preferences: UserPreferencesRepository,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(
        repository::observe,
        preferences.observe().map { it?.weightUnit ?: defaultUnitsFor(Locale.getDefault().country).weightUnit },
        dispatcher.limitedParallelism(1),
    )

    private val firstDayOfWeek = MutableStateFlow<DayOfWeek?>(null)

    val uiState: StateFlow<ProgressUiState> =
        combine(data(firstDayOfWeek.filterNotNull()), weightUnit, ::state)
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
    ): ProgressUiState {
        // The first use message stands in for the section until there is something to show.
        if (!data.hasWorkouts) {
            return ProgressUiState(ProgressUiState.sections(SectionState.Hidden), firstUse = true)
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
        val week = ThisWeekModel(rows, data.weekWorkouts, data.weekMuscles.needsBodyweight, unit)
        return ProgressUiState(ProgressUiState.sections(SectionState.Ready(week)))
    }
}
