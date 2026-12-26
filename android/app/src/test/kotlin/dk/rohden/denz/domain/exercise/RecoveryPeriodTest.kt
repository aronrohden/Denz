package dk.rohden.denz.domain.exercise

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test

class RecoveryPeriodTest {
    @Test
    fun zeroTo168HoursAreAllowed() {
        assertThat(validateRecoveryHours(0)).isNull()
        assertThat(validateRecoveryHours(168)).isNull()
        assertThat(validateRecoveryHours(-1)).isEqualTo(RecoveryError.OUT_OF_RANGE)
        assertThat(validateRecoveryHours(169)).isEqualTo(RecoveryError.OUT_OF_RANGE)
    }

    @Test
    fun hoursAreStoredAsSeconds() {
        assertThat(recoverySeconds(48)).isEqualTo(172_800.0)
        assertThat(recoveryHours(172_800.0)).isEqualTo(48)
    }

    @Test
    fun storedValuesOutsideTheRuleAreReadInsideIt() {
        assertThat(recoveryHours(-3600.0)).isEqualTo(0)
        assertThat(recoveryHours(1e12)).isEqualTo(168)
        assertThat(recoveryHours(5400.0)).isEqualTo(2)
    }

    @Test
    fun belowADayAPeriodIsShownInHours() {
        assertThat(daysAndHours(0)).isNull()
        assertThat(daysAndHours(23)).isNull()
    }

    @Test
    fun fromADayItIsShownInDaysAndHours() {
        assertThat(daysAndHours(24)).isEqualTo(DaysAndHours(1, 0))
        assertThat(daysAndHours(72)).isEqualTo(DaysAndHours(3, 0))
        assertThat(daysAndHours(54)).isEqualTo(DaysAndHours(2, 6))
        assertThat(daysAndHours(168)).isEqualTo(DaysAndHours(7, 0))
    }
}
