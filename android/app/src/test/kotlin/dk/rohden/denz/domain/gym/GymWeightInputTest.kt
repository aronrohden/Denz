package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit.KG
import dk.rohden.denz.domain.units.WeightUnit.LB
import org.junit.Test
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da-DK")
private val US = Locale.US

class GymWeightInputTest {
    private fun range(
        from: String,
        to: String,
        step: String,
        locale: Locale = US,
    ) = parseRange(from, to, step, locale, KG)

    private fun plate(
        input: String,
        locale: Locale = US,
        present: List<Plate> = emptyList(),
    ) = parsePlateWeight(input, locale, KG, present)

    @Test
    fun aRangeIsReadInTheRegionsFormat() {
        assertThat(range("1,25", "40", "1,25", DANISH)).isEqualTo(RangeInput.Valid(WeightRange(1.25, 40.0, 1.25)))
        assertThat(range("1.25", "40", "1.25")).isEqualTo(RangeInput.Valid(WeightRange(1.25, 40.0, 1.25)))
        assertThat(range("1,25", "40", "1")).isEqualTo(RangeInput.Invalid(fromAboveTo = false))
    }

    @Test
    fun anEmptyFromIsTheStep() {
        assertThat(range("", "100", "5")).isEqualTo(RangeInput.Valid(WeightRange(5.0, 100.0, 5.0)))
        assertThat(range("", "2", "5")).isEqualTo(RangeInput.Invalid(fromAboveTo = true))
    }

    @Test
    fun nothingEnteredIsNoRange() {
        assertThat(range("", " ", "")).isEqualTo(RangeInput.Empty)
    }

    @Test
    fun fromAboveToIsRefusedAndFromMayEqualTo() {
        assertThat(range("40", "20", "")).isEqualTo(RangeInput.Invalid(fromAboveTo = true))
        assertThat(range("40", "20", "2")).isEqualTo(RangeInput.Invalid(fromAboveTo = true))
        assertThat(range("20", "20", "2")).isEqualTo(RangeInput.Valid(WeightRange(20.0, 20.0, 2.0)))
    }

    @Test
    fun aRangeOutsideItsBoundsIsRefused() {
        listOf(
            range("0", "40", "2"),
            range("2", "500.01", "2"),
            range("2", "40", "0"),
            range("2", "40", "-2"),
            range("2", "40", "50.01"),
            range("2", "40", "1.125"),
            range("2", "40", "abc"),
            range("2", "", "2"),
            range("2", "40", ""),
        ).forEach { assertThat(it).isEqualTo(RangeInput.Invalid(fromAboveTo = false)) }
        assertThat(range("500", "500", "50")).isInstanceOf(RangeInput.Valid::class)
    }

    @Test
    fun poundsAreStoredAsKilogramsWithBoundsInPounds() {
        val input = parseRange("5", "100", "5", US, LB) as RangeInput.Valid

        assertThat(input.range.fromKg).isEqualTo(2.26796185)
        assertThat(input.range.toKg).isEqualTo(45.359237)
        assertThat(gymWeightEntryText(input.range.stepKg, US, LB)).isEqualTo("5")
        assertThat(parseRange("1102.31", "1102.31", "110.23", US, LB)).isInstanceOf(RangeInput.Valid::class)
        assertThat(parseRange("5", "1102.32", "5", US, LB)).isInstanceOf(RangeInput.Invalid::class)
        assertThat(parseRange("5", "100", "110.24", US, LB)).isInstanceOf(RangeInput.Invalid::class)
    }

    @Test
    fun aFieldLeftAsItIsKeepsItsStoredKilogramsInAnotherUnit() {
        val stored = WeightRange(2.0, 40.0, 2.0)

        val input = parseRange("4.41", "90", "4.41", US, LB, stored) as RangeInput.Valid

        assertThat(input.range.fromKg).isEqualTo(2.0)
        assertThat(input.range.stepKg).isEqualTo(2.0)
        assertThat(input.range.toKg).isEqualTo(40.8233133)
    }

    @Test
    fun entryTextHasNoGroupingAndTheRegionsSeparator() {
        assertThat(gymWeightEntryText(1.25, DANISH, KG)).isEqualTo("1,25")
        assertThat(gymWeightEntryText(500.0, US, LB)).isEqualTo("1102.31")
    }

    @Test
    fun aBarWeighsFromNothingToFiftyKilograms() {
        assertThat(parseBarWeight("0", US, KG)).isEqualTo(UnitInputResult.Valid(0.0))
        assertThat(parseBarWeight("12,5", DANISH, KG)).isEqualTo(UnitInputResult.Valid(12.5))
        assertThat(parseBarWeight("50.01", US, KG))
            .isEqualTo(UnitInputResult.Rejected(DecimalRejection.OutOfRange))
        assertThat(parseBarWeight("-1", US, KG)).isEqualTo(UnitInputResult.Rejected(DecimalRejection.OutOfRange))
        assertThat(parseBarWeight("1.125", US, KG)).isEqualTo(UnitInputResult.Rejected(DecimalRejection.TooPrecise))
        assertThat(parseBarWeight("110.23", US, LB)).isInstanceOf(UnitInputResult.Valid::class)
        assertThat(parseBarWeight("110.24", US, LB)).isInstanceOf(UnitInputResult.Rejected::class)
    }

    @Test
    fun aPlateIsMoreThanNothingAndAtMostFiftyKilograms() {
        assertThat(plate("1,25", DANISH)).isEqualTo(PlateInput.Valid(1.25))
        assertThat(plate("50")).isEqualTo(PlateInput.Valid(50.0))
        assertThat(plate("0")).isEqualTo(PlateInput.Rejected(DecimalRejection.OutOfRange))
        assertThat(plate("51")).isEqualTo(PlateInput.Rejected(DecimalRejection.OutOfRange))
        assertThat(plate("")).isEqualTo(PlateInput.Rejected(DecimalRejection.Empty))
        assertThat(parsePlateWeight("2.5", US, LB, emptyList())).isEqualTo(PlateInput.Valid(1.133980925))
    }

    @Test
    fun aPlateOfTheSameWholeGramsIsADuplicate() {
        assertThat(plate("20", present = listOf(Plate(20.0, 1)))).isEqualTo(PlateInput.Duplicate)
        assertThat(parsePlateWeight("2.5", US, LB, listOf(Plate(1.134, 1)))).isEqualTo(PlateInput.Duplicate)
        assertThat(plate("20.01", present = listOf(Plate(20.0, 1)))).isInstanceOf(PlateInput.Valid::class)
    }

    @Test
    fun aGymHasAtMostTwentyPlateWeights() {
        val twenty = (1..20).map { Plate(it.toDouble(), 1) }

        assertThat(plate("21", present = twenty)).isEqualTo(PlateInput.TooMany)
        assertThat(plate("20", present = twenty)).isEqualTo(PlateInput.Duplicate)
        assertThat(plate("21", present = twenty.drop(1))).isInstanceOf(PlateInput.Valid::class)
    }
}
