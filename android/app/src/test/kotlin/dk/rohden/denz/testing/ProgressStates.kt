package dk.rohden.denz.testing

import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.progress.ProgressLink
import dk.rohden.denz.domain.progress.TrendMetric
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.progress.ui.HighlightEntry
import dk.rohden.denz.progress.ui.HighlightsModel
import dk.rohden.denz.progress.ui.MuscleRow
import dk.rohden.denz.progress.ui.ProgressUiState
import dk.rohden.denz.progress.ui.SectionState
import dk.rohden.denz.progress.ui.ThisWeekModel
import dk.rohden.denz.progress.ui.TrendsModel
import dk.rohden.denz.progress.ui.TrendsRow
import dk.rohden.denz.records.ui.ShownRecord
import java.time.Instant
import java.time.LocalDate

internal fun muscle(
    name: String,
    volumeKg: Double,
    sets: Int,
    level: Emphasis,
    defaultKey: String? = "muscle." + name.lowercase().replace(' ', '_'),
) = MuscleRow(name, name, defaultKey, volumeKg, sets, level)

internal fun thisWeek(
    vararg muscles: MuscleRow,
    workouts: Int = 1,
    needsBodyweight: Boolean = false,
    unit: WeightUnit = WeightUnit.KG,
    consistency: Consistency? = null,
) = ProgressUiState(
    ProgressUiState.sections(
        SectionState.Ready(ThisWeekModel(muscles.toList(), workouts, needsBodyweight, unit, consistency)),
    ),
)

/** A week with a session of every status, from Monday 4 January 2027 on, and one workout besides them. */
internal fun mixedStrip() =
    strip(
        SessionStatus.DONE,
        SessionStatus.MISSED,
        SessionStatus.SKIPPED,
        SessionStatus.TODAY,
        SessionStatus.PLANNED,
        extra = 1,
    )

internal fun strip(
    vararg statuses: SessionStatus,
    extra: Int = 0,
) = Consistency.Sessions(
    done = statuses.count { it == SessionStatus.DONE },
    planned = statuses.count { it != SessionStatus.SKIPPED },
    segments =
        statuses.mapIndexed { index, status ->
            Consistency.Segment(LocalDate.of(2027, 1, 4).plusDays(index.toLong()), status)
        },
    extra = extra,
)

/** Every level, a group without volume, one without a region and one more than the list shows. */
internal fun busyWeek() =
    thisWeek(
        muscle("Chest", 4200.0, 9, Emphasis.STRONG),
        muscle("Quads", 3600.0, 6, Emphasis.STRONG),
        muscle("Upper back", 2400.0, 8, Emphasis.MEDIUM),
        muscle("Triceps", 1050.0, 9, Emphasis.LIGHT),
        muscle("Grip", 262.5, 3, Emphasis.LIGHT, defaultKey = null),
        muscle("Abs", 0.0, 4, Emphasis.LIGHT),
        needsBodyweight = true,
        consistency = mixedStrip(),
    )

internal fun squatRow() =
    TrendsRow(
        key = SQUAT,
        name = "Barbell Squat",
        record = ShownRecord(RecordType.HEAVIEST, RecordValue(weightKg = 105.0, reps = 5), 0),
        convention = WeightConvention.Known.TOTAL_INCL_BAR,
        lastTrained = LocalDate.of(2027, 1, 1),
    )

internal fun dumbbellRow() =
    TrendsRow(
        key = RecordKey("press", "dumbbell"),
        name = "Dumbbell Chest Press",
        record = null,
        convention = WeightConvention.Known.PER_HAND,
        lastTrained = LocalDate.of(2026, 12, 26),
    )

internal fun trendsState(vararg rows: TrendsRow) =
    ProgressUiState(
        ProgressUiState.sections(
            SectionState.Hidden,
            SectionState.Ready(TrendsModel(rows.toList(), UnitDefaults(WeightUnit.KG, DistanceUnit.KM))),
        ),
    )

internal fun highlightRecord(
    name: String,
    weightKg: Double = 85.0,
) = HighlightEntry.Record(
    name = name,
    record = ShownRecord(RecordType.HEAVIEST, RecordValue(weightKg = weightKg, reps = 5), 0),
    convention = WeightConvention.Known.TOTAL_INCL_BAR,
    date = LocalDate.of(2026, 12, 30),
    link = ProgressLink.Trend(SQUAT, TrendMetric.TOP_SET, name),
)

internal fun achievementHighlight() =
    HighlightEntry.Achievement(
        "First 100 kg",
        Instant.parse("2027-01-01T12:00:00Z"),
        ProgressLink.LogDetail("first"),
    )

internal fun highlightsState(vararg entries: HighlightEntry) =
    ProgressUiState(
        ProgressUiState.sections(
            SectionState.Hidden,
            highlights =
                SectionState.Ready(
                    HighlightsModel(entries.toList(), UnitDefaults(WeightUnit.KG, DistanceUnit.KM)),
                ),
        ),
    )
