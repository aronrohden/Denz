package dk.rohden.denz.progress.ui

import android.database.sqlite.SQLiteException
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.progress.TrendData
import dk.rohden.denz.data.progress.TrendRepository
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Downsample
import dk.rohden.denz.domain.progress.RangeFilter
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.progress.TrendPoint
import dk.rohden.denz.domain.progress.TrendRange
import dk.rohden.denz.domain.progress.TrendSeries
import dk.rohden.denz.domain.progress.TrendSummary
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.units.defaultUnitsFor
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.CoroutineContext

private const val STOP_MILLIS = 5_000L

@Immutable
data class TrendUiState(
    val loaded: Boolean = false,
    /** Null when the exercise is not known on this device. */
    val name: String? = null,
    /** None for a tracking type this version does not know. */
    val metrics: List<TrendMetric> = emptyList(),
    val metric: TrendMetric? = null,
    val range: TrendRange = TrendRange.DEFAULT,
    /** The points of the range, oldest first. */
    val points: List<TrendPoint> = emptyList(),
    /** Whether there are points outside the range when there are none in it. */
    val hasOtherPoints: Boolean = false,
    /** Where the chart opens, such as the date of a tapped record. */
    val focusedDate: LocalDate? = null,
    val chartPoints: List<TrendPoint> = emptyList(),
    val summary: TrendSummary? = null,
    val convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    val units: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
)

@HiltViewModel
class TrendViewModel internal constructor(
    private val savedState: SavedStateHandle,
    trend: (RecordKey) -> Flow<TrendData>,
    units: Flow<UnitDefaults>,
    today: Flow<LocalDate>,
    computation: CoroutineContext,
) : ViewModel() {
    @Inject
    constructor(
        savedState: SavedStateHandle,
        repository: TrendRepository,
        preferences: UserPreferencesRepository,
        dayTicker: DayTicker,
        @DefaultDispatcher dispatcher: CoroutineDispatcher,
    ) : this(
        savedState,
        repository::observeTrend,
        preferences.observe().map {
            val defaults = defaultUnitsFor(Locale.getDefault().country)
            if (it == null) defaults else UnitDefaults(it.weightUnit, it.distanceUnit)
        },
        dayTicker.today.map { it.date },
        dispatcher.limitedParallelism(1),
    )

    private val key = RecordKey(checkNotNull(savedState["exerciseId"]), savedState["optionId"])
    private val focusWorkoutId: String? = savedState["focusWorkoutId"]

    private data class Choice(
        val metric: String?,
        val range: TrendRange,
    )

    private val choice =
        combine(
            savedState.getStateFlow<String?>(METRIC, null),
            savedState.getStateFlow<String?>(RANGE, null),
        ) { metric, range ->
            Choice(metric, TrendRange.entries.firstOrNull { it.name == range } ?: TrendRange.DEFAULT)
        }

    val uiState: StateFlow<TrendUiState> =
        combine(trend(key), units, today.distinctUntilChanged(), choice, ::state)
            // The last state stays.
            .catch { if (it !is SQLiteException) throw it }
            .distinctUntilChanged()
            .flowOn(computation)
            .conflate()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_MILLIS), TrendUiState())

    fun selectMetric(metric: TrendMetric) {
        savedState[METRIC] = metric.name
    }

    fun selectRange(range: TrendRange) {
        savedState[RANGE] = range.name
    }

    private fun state(
        data: TrendData,
        units: UnitDefaults,
        today: LocalDate,
        choice: Choice,
    ): TrendUiState {
        val setup = data.setup
        val metrics = setup?.let { TrendMetric.forKey(it.trackingType, it.convention) }.orEmpty()
        val metric = metrics.firstOrNull { it.name == choice.metric } ?: metrics.firstOrNull()
        val shown = TrendUiState(loaded = true, name = data.name, range = choice.range, units = units)
        if (setup == null || metric == null) return shown
        val all =
            TrendSeries.of(metric, setup, data.sets, data.timeline) { instant, zone ->
                data.bodyweight.asOf(instant, zone)
            }
        val points = RangeFilter.apply(all, choice.range, today)
        return shown.copy(
            metrics = metrics,
            metric = metric,
            points = points,
            hasOtherPoints = points.isEmpty() && all.isNotEmpty(),
            focusedDate = points.firstOrNull { it.workoutId == focusWorkoutId }?.date,
            chartPoints = Downsample.apply(points, metric),
            summary = TrendSummary.of(points, metric, data.timeline),
            convention = setup.convention,
        )
    }

    private companion object {
        const val METRIC = "metric"
        const val RANGE = "range"
    }
}
