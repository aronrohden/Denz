package dk.rohden.denz.designsystem.chart

import android.content.res.Resources
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.ceil
import kotlin.random.Random

private val METRIC = UnitDefaults(WeightUnit.KG, DistanceUnit.KM)
private val IMPERIAL = UnitDefaults(WeightUnit.LB, DistanceUnit.MI)
private val MARCH = LocalDate.parse("2026-03-03")

@RunWith(RobolectricTestRunner::class)
class ChartAxisFormattersTest {
    private val resources: Resources get() = RuntimeEnvironment.getApplication().resources

    private fun formatters(
        tag: String,
        kind: ValueKind,
        units: UnitDefaults = METRIC,
        largest: Double = 5000.0,
    ) = ChartAxisFormatters(
        resources,
        RegionalSettings.resolve(Locale.forLanguageTag(tag), is24Hour = true, zone = ZoneOffset.UTC),
        kind,
        units,
        largest,
    )

    @Test
    fun weightsAndDatesFollowTheRegionAndUnit() {
        val danish = formatters("da-DK", ValueKind.WEIGHT)
        val american = formatters("en-US", ValueKind.WEIGHT, IMPERIAL)

        assertThat(danish.value(102.5)).isEqualTo("102,5 kg")
        assertThat(danish.date(MARCH)).isEqualTo("3. mar. 2026")
        assertThat(american.value(102.5)).isEqualTo("226 lb")
        assertThat(american.date(MARCH)).isEqualTo("Mar 3, 2026")
        assertThat(american.toDisplay(45.359237)).isEqualTo(100.0)
        assertThat(formatters("en-US", ValueKind.WEIGHT).value(4200.0)).isEqualTo("4,200 kg")
    }

    @Test
    fun anEstimateHasOneDecimal() {
        assertThat(formatters("en-US", ValueKind.ESTIMATED_WEIGHT).value(93.3333)).isEqualTo("93.3 kg")
    }

    @Test
    fun distancesAreInMetresOnlyWhileShortAndTheUnitIsKilometres() {
        assertThat(formatters("da-DK", ValueKind.DISTANCE).value(5250.0)).isEqualTo("5,25 km")
        assertThat(formatters("da-DK", ValueKind.DISTANCE, largest = 40.0).value(20.0)).isEqualTo("20 m")
        assertThat(formatters("en-US", ValueKind.DISTANCE, IMPERIAL).value(5000.0)).isEqualTo("3.11 mi")
        assertThat(formatters("en-US", ValueKind.DISTANCE, IMPERIAL, 40.0).value(40.0)).isEqualTo("0.02 mi")
    }

    @Test
    fun durationsPacesAndRepsAreRead() {
        assertThat(formatters("en-US", ValueKind.DURATION).value(95.0)).isEqualTo("1:35")
        assertThat(formatters("en-US", ValueKind.PACE).value(0.3)).isEqualTo("5:00 /km")
        assertThat(formatters("en-US", ValueKind.PACE, IMPERIAL).value(0.3)).isEqualTo("8:03 /mi")
        assertThat(formatters("en-US", ValueKind.REPS).value(12.0)).isEqualTo("12 reps")
        assertThat(formatters("en-US", ValueKind.REPS).value(1.0)).isEqualTo("1 rep")
    }

    @Test
    fun theAxisLeavesTheYearOutWhileTheChartSpansLessThanOne() {
        val danish = formatters("da-DK", ValueKind.WEIGHT)
        val american = formatters("en-US", ValueKind.WEIGHT)

        assertThat(american.axisDate(MARCH, 180)).isEqualTo("Mar 3")
        assertThat(american.axisDate(MARCH, 365)).isEqualTo("Mar 2026")
        assertThat(danish.axisDate(MARCH, 180)).isEqualTo("3. mar.")
        assertThat(danish.axisDate(MARCH, 400)).isEqualTo("mar. 2026")
    }

    @Test
    fun largeTextGetsFewerValueLabels() {
        assertThat(verticalLabelCount(1f)).isEqualTo(5)
        assertThat(verticalLabelCount(1.5f)).isEqualTo(3)
        assertThat(verticalLabelCount(2f)).isEqualTo(3)
    }

    @Test
    fun dateLabelsAreSpacedSoThatTheyNeverOverlap() {
        val random = Random(1)
        repeat(1000) {
            val span = random.nextLong(1, 4000)
            val width = random.nextInt(200, 2000).toFloat()
            val label = random.nextInt(20, 300).toFloat()

            val spacing = dateLabelSpacing(span, width, label, gap = 16f)

            if (width >= label + 16f) {
                assertThat(width * spacing / span).isGreaterThanOrEqualTo(label + 16f - 0.01f)
            } else {
                assertThat(spacing.toLong()).isGreaterThanOrEqualTo(span)
            }
        }
        // Twice the text size gives at most half as many labels.
        val normal = ceil(180.0 / dateLabelSpacing(180, 800f, 100f, 16f))
        val large = ceil(180.0 / dateLabelSpacing(180, 800f, 200f, 16f))
        assertThat(large).isLessThanOrEqualTo(normal / 2 + 1)
    }

    @Test
    fun theValueAxisFitsTheDataInRoundSteps() {
        assertThat(fittedRange(92.5, 107.0, 4, wholeNumbers = false)).isEqualTo(90.0..110.0)
        assertThat(fittedRange(100.0, 100.0, 4, wholeNumbers = false)).isEqualTo(90.0..110.0)
        assertThat(fittedRange(0.0, 0.0, 4, wholeNumbers = false)).isEqualTo(0.0..1.0)
        assertThat(fittedRange(8.0, 12.0, 4, wholeNumbers = true)).isEqualTo(8.0..12.0)
        assertThat(fittedRange(1.0, 2.0, 4, wholeNumbers = true)).isEqualTo(1.0..5.0)
        val random = Random(2)
        repeat(500) {
            val min = random.nextDouble(0.0, 500.0)
            val max = min + random.nextDouble(0.0, 500.0)

            val range = fittedRange(min, max, 2 + 2 * (it % 2), wholeNumbers = it % 3 == 0)

            assertThat(range.start).isGreaterThanOrEqualTo(0.0)
            assertThat(range.start).isLessThanOrEqualTo(min)
            assertThat(range.endInclusive).isGreaterThanOrEqualTo(max)
        }
    }
}
