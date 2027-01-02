package dk.rohden.denz.records.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordType
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

private val SET_AT = Instant.parse("2027-01-05T09:00:00Z").toEpochMilli()

private val DANISH = Locale.forLanguageTag("da-DK")

private val US_SETTINGS = RegionalSettings(Locale.US, ZoneOffset.UTC, DayOfWeek.MONDAY, "d MMM yyyy", "HH:mm")

private fun units(
    weight: WeightUnit = WeightUnit.KG,
    distance: DistanceUnit = DistanceUnit.KM,
) = UnitDefaults(weight, distance)

@RunWith(RobolectricTestRunner::class)
class RecordTextsTest {
    @get:Rule
    val rule = createComposeRule()

    private val heaviest = ShownRecord(RecordType.HEAVIEST, RecordValue(100.0, 5), SET_AT)
    private val estimate = ShownRecord(RecordType.E1RM, RecordValue(85.0, 3, estimatedKg = 93.5), SET_AT)

    private fun show(
        locale: Locale,
        unit: WeightUnit,
        vararg records: ShownRecord,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ) {
        val regional = RegionalSettings(locale, ZoneOffset.UTC, DayOfWeek.MONDAY, "d MMM yyyy", "HH:mm")
        content(regional) {
            Text(recordText(records.first(), convention, units(unit)))
            RecordsDetailContent(ShownRecords(convention, records.first(), records.toList()), units(unit))
        }
    }

    private fun content(
        regional: RegionalSettings,
        texts: @Composable () -> Unit,
    ) = rule.setContent {
        CompositionLocalProvider(LocalRegionalSettings provides regional) { Column { texts() } }
    }

    private fun shows(text: String) = rule.onNodeWithText(text).assertIsDisplayed()

    @Test
    fun aRecordReadsInPounds() {
        show(Locale.US, WeightUnit.LB, heaviest)

        shows("220.5 lb × 5")
        shows("Heaviest 220.5 lb × 5 (5 Jan 2027)")
    }

    @Test
    fun aRecordReadsInKilograms() {
        show(Locale.US, WeightUnit.KG, heaviest, estimate)

        shows("100 kg × 5")
        shows("Estimated 1RM 93.5 kg (5 Jan 2027)")
    }

    @Test
    fun aRecordReadsInTheDanishFormat() {
        show(DANISH, WeightUnit.KG, estimate)

        shows("93,5 kg")
        shows("Estimated 1RM 93,5 kg (5 jan. 2027)")
    }

    @Test
    fun danishPounds() {
        show(DANISH, WeightUnit.LB, heaviest)

        shows("220,5 lb × 5")
    }

    @Test
    fun eachConventionSaysHowItsWeightIsRead() {
        val record = ShownRecord(RecordType.HEAVIEST, RecordValue(40.0, 5), SET_AT)

        show(Locale.US, WeightUnit.KG, record, convention = WeightConvention.Known.PER_HAND)

        shows("40 kg per hand × 5")
    }

    @Test
    fun anAddedWeightAndAnAssistanceSayWhatTheyAre() {
        val added = ShownRecord(RecordType.HEAVIEST, RecordValue(15.0, 5), SET_AT)
        val assisted = ShownRecord(RecordType.LEAST_ASSISTANCE, RecordValue(20.0, 8), SET_AT)
        val repsAtWeight = ShownRecord(RecordType.REPS_AT_WEIGHT, RecordValue(61.25, 10), SET_AT)
        val bodyweight = ShownRecord(RecordType.MOST_REPS, RecordValue(reps = 25), SET_AT)
        content(US_SETTINGS) {
            Text(recordText(added, WeightConvention.Known.WEIGHTED, units(WeightUnit.KG)))
            Text(recordText(assisted, WeightConvention.Known.ASSISTED, units(WeightUnit.KG)))
            Text(recordLineText(repsAtWeight, WeightConvention.Known.STACK, units(WeightUnit.KG)))
            Text(recordText(bodyweight, WeightConvention.Known.BODYWEIGHT, units(WeightUnit.KG)))
        }

        shows("+15 kg × 5")
        shows("20 kg assistance × 8")
        shows("25 reps")
        rule.onNodeWithText("Most reps at 61.25 kg: 10", substring = true).assertIsDisplayed()
    }

    private fun showEach(
        distance: DistanceUnit,
        vararg records: Pair<RecordType, RecordValue>,
        convention: WeightConvention = WeightConvention.Known.TOTAL_INCL_BAR,
    ) = content(US_SETTINGS) {
        records.forEach { (type, value) ->
            val record = ShownRecord(type, value, SET_AT)
            Text(recordText(record, convention, units(distance = distance)))
            Text(recordLineText(record, convention, units(distance = distance)))
        }
    }

    // "Least-assistance records say assistance once"

    private val assisted = WeightConvention.Known.ASSISTED
    private val leastAssistance = ShownRecord(RecordType.LEAST_ASSISTANCE, RecordValue(20.0, 8), SET_AT)

    private fun showLeastAssistance(unit: WeightUnit) =
        content(US_SETTINGS) {
            RecordsDetailContent(ShownRecords(assisted, leastAssistance, listOf(leastAssistance)), units(unit))
            Text(recordChangeText(leastAssistance, RecordValue(30.0, 8), assisted, units(unit)))
            Text(recordText(leastAssistance, assisted, units(unit)))
        }

    @Test
    fun leastAssistanceSaysAssistanceOnceInKilograms() {
        showLeastAssistance(WeightUnit.KG)

        // The set details and the summary.
        shows("Least assistance 20 kg × 8 (5 Jan 2027)")
        shows("Least assistance 20 kg × 8, was 30 kg × 8")
        // A value without the name, as on the PB of a set.
        shows("20 kg assistance × 8")
    }

    @Test
    fun leastAssistanceSaysAssistanceOnceInPounds() {
        showLeastAssistance(WeightUnit.LB)

        shows("Least assistance 44.1 lb × 8 (5 Jan 2027)")
        shows("Least assistance 44.1 lb × 8, was 66.1 lb × 8")
        shows("44.1 lb assistance × 8")
    }

    @Test
    fun anAssistedCarrySaysAssistanceOnce() {
        val carry =
            ShownRecord(RecordType.HEAVIEST_AT_DISTANCE, RecordValue(weightKg = 20.0, distanceM = 20.0), SET_AT)
        content(US_SETTINGS) {
            Text(recordLineText(carry, assisted, units(WeightUnit.KG)))
            Text(recordLineText(carry, assisted, units(WeightUnit.LB)))
        }

        shows("Least assistance 20 kg · 20 m (5 Jan 2027)")
        shows("Least assistance 44.1 lb · 20 m (5 Jan 2027)")
    }

    @Test
    fun mostRepsAtAnAssistanceKeepsTheWord() {
        val reps = ShownRecord(RecordType.REPS_AT_WEIGHT, RecordValue(20.0, 10), SET_AT)
        content(US_SETTINGS) {
            Text(recordChangeText(reps, RecordValue(20.0, 8), assisted, units()))
        }

        shows("20 kg assistance × 10, was 20 kg assistance × 8")
    }

    @Test
    fun durationsReadInMinutesAndFromAnHourInHours() {
        showEach(
            DistanceUnit.KM,
            RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 130.0),
            RecordType.LONGEST_DURATION to RecordValue(durationSeconds = 3_730.0),
        )

        shows("2:10")
        shows("Longest 2:10 (5 Jan 2027)")
        shows("1:02:10")
    }

    @Test
    fun distancesReadInMetresBelowOneKilometre() {
        showEach(
            DistanceUnit.KM,
            RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 4_200.0),
            RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 850.0),
        )

        shows("4.2 km")
        shows("Longest 4.2 km (5 Jan 2027)")
        shows("850 m")
    }

    @Test
    fun distancesReadInMilesWithTwoDecimals() {
        showEach(DistanceUnit.MI, RecordType.LONGEST_DISTANCE to RecordValue(distanceM = 5_000.0))

        shows("3.11 mi")
    }

    @Test
    fun paceReadsPerKilometre() {
        showEach(
            DistanceUnit.KM,
            RecordType.FASTEST_PACE to RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0),
        )

        shows("5:00 /km")
        shows("Fastest pace 5:00 /km (5 Jan 2027)")
    }

    @Test
    fun paceReadsPerMile() {
        showEach(
            DistanceUnit.MI,
            RecordType.FASTEST_PACE to RecordValue(durationSeconds = 1_500.0, distanceM = 5_000.0),
        )

        shows("8:03 /mi")
        shows("Fastest pace 8:03 /mi (5 Jan 2027)")
    }

    @Test
    fun aWeightOverADistanceReadsBoth() {
        showEach(
            DistanceUnit.KM,
            RecordType.HEAVIEST_AT_DISTANCE to RecordValue(weightKg = 32.0, distanceM = 30.0),
            convention = WeightConvention.Known.PER_HAND,
        )

        shows("32 kg per hand · 30 m")
        shows("Heaviest 32 kg per hand · 30 m (5 Jan 2027)")
    }
}
