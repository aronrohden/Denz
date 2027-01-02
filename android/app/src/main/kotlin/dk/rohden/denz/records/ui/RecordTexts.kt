package dk.rohden.denz.records.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.distanceText
import dk.rohden.denz.designsystem.labelResourceId
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.format.formatDate
import dk.rohden.denz.domain.program.formatSetTime
import dk.rohden.denz.domain.records.Pace
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import java.time.Instant

private const val KILOGRAM_DIGITS = 2
private const val CONVERTED_DIGITS = 1
internal const val ESTIMATE_DIGITS = 1
private const val KILOMETRE_DIGITS = 3
private const val MILE_DIGITS = 2

/** The value of a record as it is read, such as "40 kg per hand × 5". */
@Composable
fun recordText(
    record: ShownRecord,
    convention: WeightConvention,
    units: UnitDefaults,
): String {
    val value = record.value
    val unit = units.weightUnit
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

        RecordType.LONGEST_DURATION -> {
            formatSetTime(checkNotNull(value.durationSeconds))
        }

        RecordType.LONGEST_DISTANCE -> {
            recordDistance(checkNotNull(value.distanceM), units.distanceUnit)
        }

        RecordType.FASTEST_PACE -> {
            val pace = Pace.secondsPerMetre(checkNotNull(value.durationSeconds), checkNotNull(value.distanceM))
            stringResource(
                R.string.record_pace,
                formatSetTime(pace * units.distanceUnit.toCanonical(1.0)),
                stringResource(units.distanceUnit.labelResourceId),
            )
        }

        RecordType.HEAVIEST_AT_DISTANCE -> {
            stringResource(
                R.string.record_weight_over_distance,
                weightMeasure(checkNotNull(value.weightKg), convention, unit, enteredDigits(unit)),
                recordDistance(checkNotNull(value.distanceM), units.distanceUnit),
            )
        }
    }
}

/** A record with its name and the day it was set, as listed in the set details. */
@Composable
fun recordLineText(
    record: ShownRecord,
    convention: WeightConvention,
    units: UnitDefaults,
): String {
    val regional = LocalRegionalSettings.current
    val day =
        formatDate(
            Instant.ofEpochMilli(record.achievedAtMillis),
            regional.zone,
            regional.datePattern,
            regional.locale,
        )
    return stringResource(R.string.record_dated, recordNamedText(record, convention, units), day)
}

/** A record with its name, such as "Heaviest 85 kg × 5". */
@Composable
fun recordNamedText(
    record: ShownRecord,
    convention: WeightConvention,
    units: UnitDefaults,
): String {
    val unit = units.weightUnit
    val value = record.value
    val behindName = conventionBehindName(record.type, convention)
    return when (record.type) {
        RecordType.HEAVIEST -> {
            stringResource(R.string.record_heaviest, recordText(record, convention, units))
        }

        RecordType.LEAST_ASSISTANCE -> {
            stringResource(R.string.record_least_assistance, recordText(record, behindName, units))
        }

        RecordType.E1RM -> {
            stringResource(R.string.record_estimated_one_rep_max, recordText(record, convention, units))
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

        RecordType.LONGEST_DURATION, RecordType.LONGEST_DISTANCE -> {
            stringResource(R.string.record_longest, recordText(record, convention, units))
        }

        RecordType.FASTEST_PACE -> {
            stringResource(R.string.record_fastest_pace, recordText(record, convention, units))
        }

        RecordType.HEAVIEST_AT_DISTANCE -> {
            val name =
                if (recordName(record.type, convention) == RecordName.LEAST_ASSISTANCE) {
                    R.string.record_least_assistance
                } else {
                    R.string.record_heaviest
                }
            stringResource(name, recordText(record, behindName, units))
        }
    }
}

/** A new record with what it beat, such as "Heaviest 85 kg × 5, was 80 kg × 5". */
@Composable
fun recordChangeText(
    record: ShownRecord,
    previous: RecordValue,
    convention: WeightConvention,
    units: UnitDefaults,
): String {
    // Most reps at a weight reads as the set it was, which the name would only repeat.
    val current =
        if (record.type == RecordType.REPS_AT_WEIGHT) {
            recordText(record, convention, units)
        } else {
            recordNamedText(record, convention, units)
        }
    val beaten = recordText(record.copy(value = previous), conventionBehindName(record.type, convention), units)
    return stringResource(R.string.record_change, current, beaten)
}

/** What a record is called, as shown and as spoken. */
internal enum class RecordName(
    @param:StringRes val shown: Int,
    @param:StringRes val spoken: Int,
) {
    HEAVIEST(R.string.record_name_heaviest, R.string.record_spoken_name_heaviest),
    LEAST_ASSISTANCE(R.string.record_name_least_assistance, R.string.record_spoken_name_least_assistance),
    ESTIMATED_ONE_REP_MAX(
        R.string.record_name_estimated_one_rep_max,
        R.string.record_spoken_name_estimated_one_rep_max,
    ),
    MOST_REPS(R.string.record_name_most_reps, R.string.record_spoken_name_most_reps),
    LONGEST(R.string.record_name_longest, R.string.record_spoken_name_longest),
    FASTEST_PACE(R.string.record_name_fastest_pace, R.string.record_spoken_name_fastest_pace),
}

internal fun recordName(
    type: RecordType,
    convention: WeightConvention,
): RecordName =
    when (type) {
        RecordType.HEAVIEST -> {
            RecordName.HEAVIEST
        }

        RecordType.LEAST_ASSISTANCE -> {
            RecordName.LEAST_ASSISTANCE
        }

        RecordType.E1RM -> {
            RecordName.ESTIMATED_ONE_REP_MAX
        }

        RecordType.REPS_AT_WEIGHT, RecordType.MOST_REPS -> {
            RecordName.MOST_REPS
        }

        RecordType.LONGEST_DURATION, RecordType.LONGEST_DISTANCE -> {
            RecordName.LONGEST
        }

        RecordType.FASTEST_PACE -> {
            RecordName.FASTEST_PACE
        }

        RecordType.HEAVIEST_AT_DISTANCE -> {
            if (convention == WeightConvention.Known.ASSISTED) RecordName.LEAST_ASSISTANCE else RecordName.HEAVIEST
        }
    }

/** What a value behind its record's name is read by: "Least assistance" leaves no "assistance" to say again. */
internal fun conventionBehindName(
    type: RecordType,
    convention: WeightConvention,
): WeightConvention =
    if (recordName(type, convention) == RecordName.LEAST_ASSISTANCE) {
        WeightConvention.Known.TOTAL_INCL_BAR
    } else {
        convention
    }

// A converted weight is rounded more, as its further decimals were never entered.
internal fun enteredDigits(unit: WeightUnit) = if (unit == WeightUnit.KG) KILOGRAM_DIGITS else CONVERTED_DIGITS

internal fun distanceDigits(unit: DistanceUnit) = if (unit == DistanceUnit.KM) KILOMETRE_DIGITS else MILE_DIGITS

@Composable
private fun recordDistance(
    metres: Double,
    unit: DistanceUnit,
) = distanceText(metres, unit, distanceDigits(unit))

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
