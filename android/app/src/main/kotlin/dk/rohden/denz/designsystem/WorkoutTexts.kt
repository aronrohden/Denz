package dk.rohden.denz.designsystem

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.SetValues
import dk.rohden.denz.domain.workout.Volume
import java.math.BigDecimal

private const val WEIGHT_DIGITS = 2
private const val SECONDS_PER_SPOKEN_MINUTE = 60
private const val DISTANCE_DIGITS = 3
private const val METRES_PER_KILOMETRE = 1_000

/** The values of a set as they are read, such as "8 reps · 60 kg". Missing ones are left out. */
@Composable
fun setValuesText(
    values: SetValues,
    units: UnitDefaults,
    assisted: Boolean = false,
): String {
    val locale = LocalRegionalSettings.current.locale
    val reps = values.reps?.let { pluralStringResource(R.plurals.workout_reps, it, it) }
    val weight =
        values.weightKg?.let {
            val measure = weightText(it, units.weightUnit)
            if (assisted) stringResource(R.string.workout_assistance_value, measure) else measure
        }
    val distance = values.distanceM?.let { distanceText(it, units.distanceUnit) }
    return listOfNotNull(reps, weight, distance, values.durationSeconds?.let(::formatSetTime))
        .joinToString(stringResource(R.string.workout_value_separator))
}

/** A weight in the user's unit, such as "62,5 kg". */
@Composable
fun weightText(
    kilograms: Double,
    unit: WeightUnit,
    maxFractionDigits: Int = WEIGHT_DIGITS,
): String =
    stringResource(
        R.string.program_measure,
        unit.format(kilograms, LocalRegionalSettings.current.locale, maxFractionDigits),
        stringResource(unit.labelResourceId),
    )

/** "Volume 1.440 kg", with the reps whose load is not known beside the weight. */
@Composable
fun volumeText(
    volume: Volume,
    units: UnitDefaults,
    maxFractionDigits: Int = WEIGHT_DIGITS,
): String {
    val parts =
        listOfNotNull(
            volume.kilograms.takeIf { it > 0 }?.let { weightText(it, units.weightUnit, maxFractionDigits) },
            volume.bodyweightReps.takeIf { it > 0 }?.let {
                pluralStringResource(R.plurals.workout_bodyweight_reps, it, it)
            },
        ).ifEmpty { listOf(weightText(volume.kilograms, units.weightUnit, maxFractionDigits)) }
    return stringResource(
        R.string.workout_volume,
        parts.joinToString(stringResource(R.string.workout_volume_separator)),
    )
}

/** Short distances are read in metres where the unit is kilometres. */
@Composable
fun distanceText(
    metres: Double,
    unit: DistanceUnit,
    maxFractionDigits: Int = DISTANCE_DIGITS,
): String {
    val locale = LocalRegionalSettings.current.locale
    return if (unit == DistanceUnit.KM && metres < METRES_PER_KILOMETRE) {
        stringResource(
            R.string.program_measure,
            formatNumber(BigDecimal.valueOf(metres), locale, WEIGHT_DIGITS),
            stringResource(R.string.unit_m),
        )
    } else {
        stringResource(
            R.string.program_measure,
            unit.format(metres, locale, maxFractionDigits),
            stringResource(unit.labelResourceId),
        )
    }
}

/** A duration as a screen reader should say it. */
fun Resources.spokenDuration(seconds: Int): String {
    val minutes = seconds / SECONDS_PER_SPOKEN_MINUTE
    val rest = seconds % SECONDS_PER_SPOKEN_MINUTE
    return listOfNotNull(
        minutes.takeIf { it > 0 }?.let { getQuantityString(R.plurals.exercise_cooldown_minutes, it, it) },
        rest.takeIf { it > 0 || minutes == 0 }?.let { getQuantityString(R.plurals.exercise_cooldown_seconds, it, it) },
    ).joinToString(" ")
}
