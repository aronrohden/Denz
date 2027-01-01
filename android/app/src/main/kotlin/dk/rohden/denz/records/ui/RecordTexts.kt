package dk.rohden.denz.records.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.format.formatDate
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.units.WeightUnit
import java.time.Instant

private const val KILOGRAM_DIGITS = 2
private const val CONVERTED_DIGITS = 1
private const val ESTIMATE_DIGITS = 1

/** The value of a record as it is read, such as "40 kg per hand × 5". */
@Composable
fun recordText(
    record: ShownRecord,
    convention: WeightConvention,
    unit: WeightUnit,
): String {
    val value = record.value
    return when (record.type) {
        RecordType.MOST_REPS -> {
            val reps = checkNotNull(value.reps)
            pluralStringResource(R.plurals.workout_reps, reps, reps)
        }

        RecordType.E1RM -> {
            weightMeasure(checkNotNull(value.estimatedKg), convention, unit, ESTIMATE_DIGITS)
        }

        RecordType.HEAVIEST, RecordType.LEAST_ASSISTANCE, RecordType.REPS_AT_WEIGHT -> {
            stringResource(
                R.string.record_weight_times_reps,
                weightMeasure(checkNotNull(value.weightKg), convention, unit, enteredDigits(unit)),
                checkNotNull(value.reps),
            )
        }
    }
}

/** A record with its name and the day it was set, as listed in the set details. */
@Composable
fun recordLineText(
    record: ShownRecord,
    convention: WeightConvention,
    unit: WeightUnit,
): String {
    val regional = LocalRegionalSettings.current
    val value = record.value
    val named =
        when (record.type) {
            RecordType.HEAVIEST -> {
                stringResource(R.string.record_heaviest, recordText(record, convention, unit))
            }

            RecordType.LEAST_ASSISTANCE -> {
                stringResource(R.string.record_least_assistance, recordText(record, convention, unit))
            }

            RecordType.E1RM -> {
                stringResource(R.string.record_estimated_one_rep_max, recordText(record, convention, unit))
            }

            RecordType.REPS_AT_WEIGHT -> {
                stringResource(
                    R.string.record_reps_at_weight,
                    weightMeasure(checkNotNull(value.weightKg), convention, unit, enteredDigits(unit)),
                    checkNotNull(value.reps),
                )
            }

            RecordType.MOST_REPS -> {
                stringResource(R.string.record_most_reps, checkNotNull(value.reps))
            }
        }
    val day =
        formatDate(
            Instant.ofEpochMilli(record.achievedAtMillis),
            regional.zone,
            regional.datePattern,
            regional.locale,
        )
    return stringResource(R.string.record_dated, named, day)
}

// A converted weight is rounded more, as its further decimals were never entered.
private fun enteredDigits(unit: WeightUnit) = if (unit == WeightUnit.KG) KILOGRAM_DIGITS else CONVERTED_DIGITS

@Composable
private fun weightMeasure(
    kilograms: Double,
    convention: WeightConvention,
    unit: WeightUnit,
    maxFractionDigits: Int,
): String {
    val measure =
        stringResource(
            R.string.program_measure,
            unit.format(kilograms, LocalRegionalSettings.current.locale, maxFractionDigits),
            stringResource(unit.labelResourceId),
        )
    return when (convention) {
        WeightConvention.Known.PER_HAND -> stringResource(R.string.program_weight_per_hand, measure)
        WeightConvention.Known.WEIGHTED -> stringResource(R.string.record_added_weight, measure)
        WeightConvention.Known.ASSISTED -> stringResource(R.string.workout_assistance_value, measure)
        else -> measure
    }
}
