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
            Text(recordText(records.first(), convention, unit))
            RecordsDetailContent(ShownRecords(convention, records.first(), records.toList()), unit)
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
        val regional = RegionalSettings(Locale.US, ZoneOffset.UTC, DayOfWeek.MONDAY, "d MMM yyyy", "HH:mm")
        val bodyweight = ShownRecord(RecordType.MOST_REPS, RecordValue(reps = 25), SET_AT)
        content(regional) {
            Text(recordText(added, WeightConvention.Known.WEIGHTED, WeightUnit.KG))
            Text(recordText(assisted, WeightConvention.Known.ASSISTED, WeightUnit.KG))
            Text(recordLineText(repsAtWeight, WeightConvention.Known.STACK, WeightUnit.KG))
            Text(recordText(bodyweight, WeightConvention.Known.BODYWEIGHT, WeightUnit.KG))
        }

        shows("+15 kg × 5")
        shows("20 kg assistance × 8")
        shows("25 reps")
        rule.onNodeWithText("Most reps at 61.25 kg: 10", substring = true).assertIsDisplayed()
    }
}
