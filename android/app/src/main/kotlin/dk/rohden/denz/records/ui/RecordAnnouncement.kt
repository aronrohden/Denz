package dk.rohden.denz.records.ui

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.spokenDuration
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.format.formatNumber
import dk.rohden.denz.domain.records.Pace
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import java.math.BigDecimal
import kotlin.math.roundToInt

private const val WEIGHT_DIGITS = 2
private const val CONVERTED_DIGITS = 1
private const val METRE_DIGITS = 2
private const val KILOMETRE_DIGITS = 3
private const val MILE_DIGITS = 2
private const val METRES_PER_KILOMETRE = 1000.0

/** "New personal record, heaviest, 82.5 kilograms times 5", with every unit in full. */
@Composable
fun recordAnnouncement(
    record: ShownRecord,
    convention: WeightConvention,
    units: UnitDefaults,
): String =
    stringResource(
        R.string.record_announcement,
        stringResource(spokenNameResourceId(record.type, convention)),
        spokenValue(record, convention, units),
    )

/** "heaviest 85 kilograms times 5, was 80 kilograms times 5" */
@Composable
fun spokenRecordChange(
    record: ShownRecord,
    previous: RecordValue,
    convention: WeightConvention,
    units: UnitDefaults,
): String =
    stringResource(
        R.string.record_spoken_change,
        stringResource(spokenNameResourceId(record.type, convention)),
        spokenValue(record, convention, units),
        spokenValue(record.copy(value = previous), convention, units),
    )

@Composable
private fun spokenValue(
    record: ShownRecord,
    convention: WeightConvention,
    units: UnitDefaults,
): String {
    val value = record.value
    return when (record.type) {
        RecordType.MOST_REPS -> {
            val reps = checkNotNull(value.reps)
            pluralStringResource(R.plurals.workout_reps, reps, reps)
        }

        RecordType.E1RM -> {
            spokenWeight(checkNotNull(value.estimatedKg), convention, units.weightUnit, CONVERTED_DIGITS)
        }

        RecordType.HEAVIEST, RecordType.LEAST_ASSISTANCE, RecordType.REPS_AT_WEIGHT -> {
            stringResource(
                R.string.record_spoken_times,
                spokenWeight(checkNotNull(value.weightKg), convention, units.weightUnit),
                checkNotNull(value.reps),
            )
        }

        RecordType.LONGEST_DURATION -> {
            LocalResources.current.spokenDuration(checkNotNull(value.durationSeconds).roundToInt())
        }

        RecordType.LONGEST_DISTANCE -> {
            spokenDistance(checkNotNull(value.distanceM), units.distanceUnit)
        }

        RecordType.FASTEST_PACE -> {
            val pace = Pace.secondsPerMetre(checkNotNull(value.durationSeconds), checkNotNull(value.distanceM))
            val perUnit =
                if (units.distanceUnit == DistanceUnit.KM) {
                    R.string.record_spoken_pace_per_kilometre
                } else {
                    R.string.record_spoken_pace_per_mile
                }
            val seconds = (pace * units.distanceUnit.toCanonical(1.0)).roundToInt()
            stringResource(perUnit, LocalResources.current.spokenDuration(seconds))
        }

        RecordType.HEAVIEST_AT_DISTANCE -> {
            stringResource(
                R.string.record_spoken_over_distance,
                spokenWeight(checkNotNull(value.weightKg), convention, units.weightUnit),
                spokenDistance(checkNotNull(value.distanceM), units.distanceUnit),
            )
        }
    }
}

@Composable
private fun spokenWeight(
    kilograms: Double,
    convention: WeightConvention,
    unit: WeightUnit,
    maxFractionDigits: Int = if (unit == WeightUnit.KG) WEIGHT_DIGITS else CONVERTED_DIGITS,
): String {
    val number = unit.format(kilograms, LocalRegionalSettings.current.locale, maxFractionDigits)
    val words = if (unit == WeightUnit.KG) R.plurals.record_spoken_kilograms else R.plurals.record_spoken_pounds
    val measure = spokenMeasure(words, number)
    return when (convention) {
        WeightConvention.Known.PER_HAND -> stringResource(R.string.program_weight_per_hand, measure)
        WeightConvention.Known.WEIGHTED -> stringResource(R.string.record_spoken_added_weight, measure)
        WeightConvention.Known.ASSISTED -> stringResource(R.string.workout_assistance_value, measure)
        else -> measure
    }
}

@Composable
private fun spokenDistance(
    metres: Double,
    unit: DistanceUnit,
): String {
    val locale = LocalRegionalSettings.current.locale
    return if (unit == DistanceUnit.KM && metres < METRES_PER_KILOMETRE) {
        spokenMeasure(R.plurals.record_spoken_metres, formatNumber(BigDecimal.valueOf(metres), locale, METRE_DIGITS))
    } else {
        val km = unit == DistanceUnit.KM
        spokenMeasure(
            if (km) R.plurals.record_spoken_kilometres else R.plurals.record_spoken_miles,
            unit.format(metres, locale, if (km) KILOMETRE_DIGITS else MILE_DIGITS),
        )
    }
}

@Composable
private fun spokenMeasure(
    @PluralsRes words: Int,
    number: String,
): String = pluralStringResource(words, if (number == "1") 1 else 2, number)

@StringRes
private fun spokenNameResourceId(
    type: RecordType,
    convention: WeightConvention,
): Int =
    when (recordNameResourceId(type, convention)) {
        R.string.record_name_heaviest -> R.string.record_spoken_name_heaviest
        R.string.record_name_least_assistance -> R.string.record_spoken_name_least_assistance
        R.string.record_name_estimated_one_rep_max -> R.string.record_spoken_name_estimated_one_rep_max
        R.string.record_name_most_reps -> R.string.record_spoken_name_most_reps
        R.string.record_name_longest -> R.string.record_spoken_name_longest
        else -> R.string.record_spoken_name_fastest_pace
    }
