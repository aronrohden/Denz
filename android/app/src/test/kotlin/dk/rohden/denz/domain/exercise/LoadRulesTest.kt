package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import org.junit.Test

private const val W = 20.0
private const val B = 80.0

class LoadRulesTest {
    private fun load(convention: Known) = LoadRules.load(convention, W, B)

    @Test
    fun totalInclBarIsTheEnteredWeight() = assertThat(load(Known.TOTAL_INCL_BAR)).isEqualTo(20.0)

    @Test
    fun perHandIsTheEnteredWeightInEachHand() = assertThat(load(Known.PER_HAND)).isEqualTo(40.0)

    @Test
    fun singleImplementAndStackAreTheEnteredWeight() {
        assertThat(load(Known.SINGLE)).isEqualTo(20.0)
        assertThat(load(Known.STACK)).isEqualTo(20.0)
    }

    @Test
    fun bodyweightTakesNoWeightAndLoadsTheBody() {
        assertThat(LoadRules.weightEntered(Known.BODYWEIGHT)).isFalse()
        assertThat(load(Known.BODYWEIGHT)).isEqualTo(80.0)
        assertThat(Known.entries.filter { it != Known.BODYWEIGHT }.all(LoadRules::weightEntered)).isTrue()
    }

    @Test
    fun weightedAddsToTheBodyAndAssistedTakesFromIt() {
        assertThat(load(Known.WEIGHTED)).isEqualTo(100.0)
        assertThat(load(Known.ASSISTED)).isEqualTo(60.0)
    }

    @Test
    fun theLoadIsUnknownWhenTheBodyweightIsNeededAndMissing() {
        listOf(Known.BODYWEIGHT, Known.WEIGHTED, Known.ASSISTED).forEach {
            assertThat(LoadRules.load(it, W, bodyweight = null), name = it.code).isNull()
        }
        assertThat(LoadRules.load(Known.PER_HAND, W, bodyweight = null)).isEqualTo(40.0)
    }

    @Test
    fun assistedPrefersLessAndItsHarderStepTakesHelpAway() {
        assertThat(LoadRules.betterDirection(Known.ASSISTED)).isEqualTo(BetterDirection.LOWER)
        assertThat(LoadRules.nextHarder(Known.ASSISTED, value = 25.0, step = 5.0)).isEqualTo(20.0)
        assertThat(LoadRules.nextHarder(Known.ASSISTED, value = 2.5, step = 5.0)).isEqualTo(0.0)
    }

    @Test
    fun everyOtherConventionPrefersMoreWeight() {
        Known.entries.filter { it != Known.ASSISTED }.forEach {
            assertThat(LoadRules.betterDirection(it), name = it.code).isEqualTo(BetterDirection.HIGHER)
        }
        assertThat(LoadRules.nextHarder(Known.TOTAL_INCL_BAR, value = 100.0, step = 2.5)).isEqualTo(102.5)
    }
}
