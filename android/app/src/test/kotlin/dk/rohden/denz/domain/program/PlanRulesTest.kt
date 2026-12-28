package dk.rohden.denz.domain.program

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.format.DecimalParseResult
import dk.rohden.denz.domain.format.DecimalRejection
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitInputResult
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Test
import java.math.BigDecimal
import java.util.Locale

private val DANISH = Locale.forLanguageTag("da-DK")

class PlanRulesTest {
    private fun invalid(error: NameError) = NameResult.Invalid(error)

    @Test
    fun aProgramNameWithALineBreakOrOnlySpacesIsNotValid() {
        assertThat(validateProgramName("Push\nPull")).isEqualTo(invalid(NameError.INVALID_CHARACTERS))
        assertThat(validateProgramName("Push\n")).isEqualTo(invalid(NameError.INVALID_CHARACTERS))
        assertThat(validateProgramName("   ")).isEqualTo(invalid(NameError.EMPTY))
        assertThat(validateProgramName("")).isEqualTo(invalid(NameError.EMPTY))
    }

    @Test
    fun aProgramNameIsTrimmedAndCountedInCodePoints() {
        val longest = "\uD83D\uDCAA".repeat(60)

        assertThat(validateProgramName("  My split  ")).isEqualTo(NameResult.Valid("My split"))
        assertThat(validateProgramName(longest)).isEqualTo(NameResult.Valid(longest))
        assertThat(validateProgramName(longest + "a")).isEqualTo(invalid(NameError.TOO_LONG))
    }

    @Test
    fun aPhaseOrSessionNameMayBeEmptyAndHasAtMostFortyCharacters() {
        assertThat(validatePlanName("  ")).isEqualTo(NameResult.Valid(""))
        assertThat(validatePlanName("a".repeat(40))).isEqualTo(NameResult.Valid("a".repeat(40)))
        assertThat(validatePlanName("a".repeat(41))).isEqualTo(invalid(NameError.TOO_LONG))
        assertThat(validatePlanName("a\tb")).isEqualTo(invalid(NameError.INVALID_CHARACTERS))
    }

    @Test
    fun notesKeepLineBreaksAndSpaces() {
        assertThat(validateNotes(" Slow\r\ndown ")).isEqualTo(NameResult.Valid(" Slow\r\ndown "))
        assertThat(validateNotes("a".repeat(1_000))).isEqualTo(NameResult.Valid("a".repeat(1_000)))
        assertThat(validateNotes("a".repeat(1_001))).isEqualTo(invalid(NameError.TOO_LONG))
        assertThat(validateNotes("a\u0000")).isEqualTo(invalid(NameError.INVALID_CHARACTERS))
    }

    @Test
    fun repsOutsideOneToOneThousandAreNotValid() {
        val outOfRange = DecimalParseResult.Rejected(DecimalRejection.OutOfRange)

        assertThat(parseReps("0", DANISH)).isEqualTo(outOfRange)
        assertThat(parseReps("1001", DANISH)).isEqualTo(outOfRange)
        assertThat(parseReps("1", DANISH)).isEqualTo(DecimalParseResult.Valid(BigDecimal("1")))
        assertThat(parseReps("1000", DANISH)).isEqualTo(DecimalParseResult.Valid(BigDecimal("1000")))
        assertThat(parseReps("5,5", DANISH)).isEqualTo(DecimalParseResult.Rejected(DecimalRejection.TooPrecise))
    }

    @Test
    fun aWeightInTheRegionsFormatIsReadAsKilograms() {
        assertThat(parseWeight("62,5", WeightUnit.KG, DANISH)).isEqualTo(UnitInputResult.Valid(62.5))
    }

    @Test
    fun aWeightInPoundsIsKeptInKilogramsAndShownAsTyped() {
        val parsed = parseWeight("135", WeightUnit.LB, Locale.US) as UnitInputResult.Valid

        assertThat(parsed.canonicalValue).isEqualTo(135 * 0.45359237)
        assertThat(WeightUnit.LB.format(parsed.canonicalValue, Locale.US, 2)).isEqualTo("135")
    }

    @Test
    fun aWeightGoesUpToOneThousandKilogramsInEitherUnit() {
        val outOfRange = UnitInputResult.Rejected(DecimalRejection.OutOfRange)

        assertThat(parseWeight("0", WeightUnit.KG, Locale.US)).isEqualTo(UnitInputResult.Valid(0.0))
        assertThat(parseWeight("1000", WeightUnit.KG, Locale.US)).isEqualTo(UnitInputResult.Valid(1_000.0))
        assertThat(parseWeight("1000.01", WeightUnit.KG, Locale.US)).isEqualTo(outOfRange)
        assertThat(parseWeight("-1", WeightUnit.KG, Locale.US)).isEqualTo(outOfRange)
        assertThat(parseWeight("2204.62", WeightUnit.LB, Locale.US)).isInstanceOf<UnitInputResult.Valid>()
        assertThat(parseWeight("2204.63", WeightUnit.LB, Locale.US)).isEqualTo(outOfRange)
    }

    @Test
    fun aDistanceIsMoreThanNothingAndAtMostOneThousandKilometres() {
        val outOfRange = UnitInputResult.Rejected(DecimalRejection.OutOfRange)

        assertThat(parseDistance("0", DistanceUnit.KM, Locale.US)).isEqualTo(outOfRange)
        assertThat(parseDistance("0.001", DistanceUnit.KM, Locale.US)).isEqualTo(UnitInputResult.Valid(1.0))
        assertThat(parseDistance("1000", DistanceUnit.KM, Locale.US)).isEqualTo(UnitInputResult.Valid(1_000_000.0))
        assertThat(parseDistance("1000.001", DistanceUnit.KM, Locale.US)).isEqualTo(outOfRange)
        assertThat(parseDistance("621.371", DistanceUnit.MI, Locale.US)).isInstanceOf<UnitInputResult.Valid>()
        assertThat(parseDistance("621.372", DistanceUnit.MI, Locale.US)).isEqualTo(outOfRange)
    }

    @Test
    fun aSetTimeIsReadAsMinutesOrHours() {
        assertThat(parseSetTime("0:01")).isEqualTo(1)
        assertThat(parseSetTime(" 1:30 ")).isEqualTo(90)
        assertThat(parseSetTime("90:00")).isEqualTo(5_400)
        assertThat(parseSetTime("24:00:00")).isEqualTo(86_400)
        listOf("0:00", "24:00:01", "1:60", "90", "1:2", "", "-1:00").forEach {
            assertThat(parseSetTime(it), it).isEqualTo(null)
        }
    }

    @Test
    fun aCooldownIsAWholeStepWithinTenMinutes() {
        assertThat(isValidCooldown(0)).isTrue()
        assertThat(isValidCooldown(600)).isTrue()
        assertThat(isValidCooldown(605)).isFalse()
        assertThat(isValidCooldown(7)).isFalse()
        assertThat(isValidCooldown(-5)).isFalse()
    }

    @Test
    fun nothingIsAddedBeyondTheLimits() {
        fun sets(count: Int) = List(count) { set("s$it", SetKind.Known.WORKING) }

        fun block(count: Int) = Block("b", "e", null, null, null, null, false, sets(count))

        fun session(blocks: Int) = Session("s", null, null, List(blocks) { block(1) })

        fun day(sessions: Int) = Day("d", false, List(sessions) { session(0) })

        fun phase(days: Int) = Phase("p", null, PhaseLength.Once, 0, List(days) { day(0) })

        fun program(phases: Int) = Program("id", "Name", Lifecycle.Known.DRAFT, null, null, List(phases) { phase(0) })

        assertThat(canAddPhase(program(19))).isTrue()
        assertThat(canAddPhase(program(20))).isFalse()
        assertThat(canAddDay(phase(59))).isTrue()
        assertThat(canAddDay(phase(60))).isFalse()
        assertThat(canAddSession(day(4))).isTrue()
        assertThat(canAddSession(day(5))).isFalse()
        assertThat(canAddBlock(session(39))).isTrue()
        assertThat(canAddBlock(session(40))).isFalse()
        assertThat(canAddSet(block(49))).isTrue()
        assertThat(canAddSet(block(50))).isFalse()
    }

    @Test
    fun theLastWorkingSetStays() {
        val warmup = set("w", SetKind.Known.WARMUP)
        val working = set("a", SetKind.Known.WORKING)
        val block = Block("b", "e", null, null, null, null, false, listOf(warmup, working))

        assertThat(canRemoveSet(block, warmup)).isTrue()
        assertThat(canRemoveSet(block, working)).isFalse()
        assertThat(canRemoveSet(block.copy(sets = listOf(working, set("c", SetKind.Known.WORKING))), working)).isTrue()
    }

    private fun set(
        id: String,
        kind: SetKind,
    ) = PlanSet(id, kind, null, null, null, null, null, null)
}
