package dk.rohden.denz.testing

import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.progress.Consistency
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.progress.ui.MuscleRow
import dk.rohden.denz.progress.ui.ProgressUiState
import dk.rohden.denz.progress.ui.SectionState
import dk.rohden.denz.progress.ui.ThisWeekModel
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
