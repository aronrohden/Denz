package dk.rohden.denz.testing

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.progress.TrendData
import dk.rohden.denz.data.workout.BodyweightLookup
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.progress.TrendSet
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordSet
import dk.rohden.denz.domain.records.RecordSetup
import dk.rohden.denz.domain.records.RecordTimeline
import dk.rohden.denz.domain.records.setup
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.progress.ui.TrendViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.EmptyCoroutineContext

internal val SQUAT = RecordKey("squat", "barbell")
internal val TREND_TODAY: LocalDate = LocalDate.parse("2027-01-02")

/** The only set of the workout of [date], which is named after it. */
internal fun trendSet(
    date: LocalDate,
    weightKg: Double? = null,
    reps: Int? = 1,
    seconds: Double? = null,
    metres: Double? = null,
    trackingType: TrackingType = TrackingType.Known.REPS_WEIGHT,
    convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    kind: SetKind = SetKind.Known.WORKING,
): TrendSet {
    val startedAt = date.atTime(12, 0).toInstant(ZoneOffset.UTC)
    val set =
        RecordSet(
            setId = "$date-$weightKg-$kind",
            workoutId = date.toString(),
            startedAt = startedAt,
            completedAt = startedAt,
            entryPosition = 0,
            setPosition = 0,
            trackingType = trackingType,
            convention = convention,
            reps = reps,
            weightKg = weightKg,
            durationSeconds = seconds,
            distanceM = metres,
        )
    return TrendSet(set, kind, "UTC")
}

internal fun trendData(
    sets: List<TrendSet>,
    name: String? = "Barbell Squat",
    setup: RecordSetup = setup(),
) = TrendData(
    name = name,
    setup = setup,
    sets = sets,
    timeline = RecordTimeline.fold(SQUAT, sets.filter { it.kind == SetKind.Known.WORKING }.map { it.set }, setup),
    bodyweight = BodyweightLookup { _, _ -> null },
)

/** 14 workouts over half a year, from 80 to 92.5 kg with two records. */
internal fun risingSquat() =
    listOf(80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 85.0, 82.5, 82.5, 82.5, 82.5, 82.5, 82.5, 92.5)
        .mapIndexed { index, weight -> trendSet(TREND_TODAY.minusDays((13 - index) * 10L), weight) }

internal fun trendViewModel(
    data: Flow<TrendData>,
    saved: SavedStateHandle = SavedStateHandle(mapOf("exerciseId" to SQUAT.exerciseId, "optionId" to SQUAT.optionId)),
    units: Flow<UnitDefaults> = MutableStateFlow(UnitDefaults(WeightUnit.KG, DistanceUnit.KM)),
) = TrendViewModel(saved, { data }, units, MutableStateFlow(TREND_TODAY), EmptyCoroutineContext)
