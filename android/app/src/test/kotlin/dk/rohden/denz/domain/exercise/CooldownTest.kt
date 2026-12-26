package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test

class CooldownTest {
    @Test
    fun aCooldownIsShownAsMinutesAndSeconds() {
        assertThat(cooldownText(90)).isEqualTo("1:30")
        assertThat(cooldownText(0)).isEqualTo("0:00")
        assertThat(cooldownText(125)).isEqualTo("2:05")
        assertThat(cooldownText(600)).isEqualTo("10:00")
    }

    @Test
    fun typedMinutesAndSecondsAreReadInWholeSteps() {
        assertThat(parseCooldown("2:00")).isEqualTo(120)
        assertThat(parseCooldown(" 1:32 ")).isEqualTo(90)
        assertThat(parseCooldown("1:33")).isEqualTo(95)
        assertThat(parseCooldown("120")).isNull()
        assertThat(parseCooldown("1:60")).isNull()
        assertThat(parseCooldown("")).isNull()
    }

    @Test
    fun aStoredValueOutOfRangeIsBroughtIntoIt() {
        assertThat(cooldownSeconds(-5.0)).isEqualTo(0)
        assertThat(cooldownSeconds(90.0)).isEqualTo(90)
        assertThat(cooldownSeconds(100_000.0)).isEqualTo(600)
    }
}
