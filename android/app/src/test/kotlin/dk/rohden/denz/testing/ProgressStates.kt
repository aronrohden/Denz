package dk.rohden.denz.testing

import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.progress.ui.MuscleRow
import dk.rohden.denz.progress.ui.ProgressUiState
import dk.rohden.denz.progress.ui.SectionState
import dk.rohden.denz.progress.ui.ThisWeekModel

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
) = ProgressUiState(
    ProgressUiState.sections(
        SectionState.Ready(ThisWeekModel(muscles.toList(), workouts, needsBodyweight, unit)),
    ),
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
    )
