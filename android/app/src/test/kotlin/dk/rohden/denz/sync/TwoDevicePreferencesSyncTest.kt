package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.SyncDevice
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration

/** Profile and account preferences, including device-local theme settings and conflict ordering. */
@RunWith(RobolectricTestRunner::class)
internal class TwoDevicePreferencesSyncTest : TwoDeviceSyncFixture() {
    @Test
    fun aNameChangedOnThePhoneReachesTheTablet() =
        runTest {
            signInBoth()
            later()
            phone.fixture.localUser.setDisplayName("Aron R")
            sync(phone, tablet)

            assertThat(tablet.name()).isEqualTo("Aron R")
        }

    @Test
    fun aUnitSetOnTheTabletReachesThePhone() =
        runTest {
            signInBoth()
            later()
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(tablet, phone)

            assertThat(weightUnit(phone)).isEqualTo(WeightUnit.LB)
        }

    @Test
    fun theThemeStaysOnItsDevice() =
        runTest {
            signInBoth()
            later()
            phone.fixture.device.setTheme(ThemePreference.DARK)
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(phone, tablet)

            val theme =
                tablet.fixture.device
                    .observe()
                    .first()
                    .theme
            assertThat(theme).isEqualTo(ThemePreference.SYSTEM)
            assertThat(server.rows().map { it.type }.toSet()).isEqualTo(setOf("user_preferences"))
            assertThat(server.row("user_preferences")!!.fields.keys)
                .isEqualTo(
                    setOf(
                        "weight_unit",
                        "distance_unit",
                        "pb_min_reps_default",
                        "recovery_mode",
                        "cross_program_recovery",
                        "show_default_exercises",
                        "show_default_programs",
                        "default_gym_id",
                        "auto_finish_inactivity",
                        "auto_finish_inactivity_seconds",
                        "auto_finish_midnight",
                        "auto_finish_new_start",
                    ),
                )
        }

    @Test
    fun editsOfDifferentFieldsAreBothKeptWhenThePhoneSyncsFirst() = differentFields(phoneFirst = true)

    @Test
    fun editsOfDifferentFieldsAreBothKeptWhenTheTabletSyncsFirst() = differentFields(phoneFirst = false)

    @Test
    fun differentRecoverySettingsChangedOnTwoDevicesAreBothKept() =
        runTest {
            signInBoth()
            later()
            phone.fixture.preferences.setRecoveryMode(RecoveryMode.OFF)
            tablet.fixture.preferences.setCrossProgramRecovery(true)

            sync(phone, tablet)
            sync(tablet, phone)

            listOf(phone, tablet).forEach { device ->
                val stored =
                    device.fixture.database
                        .userPreferencesDao()
                        .findLive()!!
                assertThat(stored.recoveryMode).isEqualTo(RecoveryMode.OFF.code)
                assertThat(stored.crossProgramRecovery).isEqualTo(true)
            }
            val cloud = server.row("user_preferences")!!.fields
            assertThat(cloud.getValue("recovery_mode").v).isEqualTo(RecoveryMode.OFF.code)
            assertThat(cloud.getValue("cross_program_recovery").v).isEqualTo(true)
        }

    @Test
    fun laterRecoveryModeChangeWinsWhenBothDevicesSync() =
        runTest {
            signInBoth()
            later()
            phone.fixture.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            sync(phone, tablet)
            later()
            tablet.fixture.preferences.setRecoveryMode(RecoveryMode.OFF)

            sync(tablet, phone)

            listOf(phone, tablet).forEach { device ->
                assertThat(
                    device.fixture.database
                        .userPreferencesDao()
                        .findLive()
                        ?.recoveryMode,
                ).isEqualTo(RecoveryMode.OFF.code)
            }
        }

    @Test
    fun aFreshDeviceDoesNotOverrideTheAccountRecoverySettingsWithItsDefaults() =
        runTest {
            phone.signIn()
            later()
            phone.fixture.preferences.setRecoveryMode(RecoveryMode.REFUSE)
            phone.fixture.preferences.setCrossProgramRecovery(true)
            sync(phone)
            val fresh = SyncDevice(folder.root.resolve("fresh"), server)
            try {
                fresh.signIn()
                sync(fresh)

                val stored =
                    fresh.fixture.database
                        .userPreferencesDao()
                        .findLive()!!
                assertThat(stored.recoveryMode).isEqualTo(RecoveryMode.REFUSE.code)
                assertThat(stored.crossProgramRecovery).isEqualTo(true)
                assertThat(
                    server
                        .row("user_preferences")!!
                        .fields
                        .getValue("recovery_mode")
                        .v,
                ).isEqualTo(RecoveryMode.REFUSE.code)
            } finally {
                fresh.close()
            }
        }

    @Test
    fun theLaterEditOfAFieldWinsWhenTheEarlierOneSyncsFirst() = sameField(earlierFirst = true)

    @Test
    fun theLaterEditOfAFieldWinsWhenItSyncsFirst() = sameField(earlierFirst = false)

    @Test
    fun anEditMadeAfterSeeingTheOtherDeviceWinsDespiteASlowClock() =
        runTest {
            signInBoth()
            tablet.clock.now -= Duration.ofMinutes(10)

            later()
            phone.fixture.localUser.setDisplayName("Aron")
            sync(phone, tablet)
            tablet.fixture.localUser.setDisplayName("Aron R")
            sync(tablet, phone)

            assertThat(phone.name()).isEqualTo("Aron R")
            assertThat(tablet.name()).isEqualTo("Aron R")
        }

    @Test
    fun editsWithTheSameChangeTimeEndTheSameOnBothDevices() =
        runTest {
            signInBoth()
            later()
            tablet.clock.now = phone.clock.now
            phone.fixture.localUser.setDisplayName("Phone")
            tablet.fixture.localUser.setDisplayName("Tablet")

            sync(phone, tablet, phone)

            assertThat(phone.name()).isEqualTo("Phone")
            assertThat(tablet.name()).isEqualTo("Phone")
        }

    @Test
    fun aClockAYearAheadCannotWinForever() =
        runTest {
            signInBoth()
            phone.clock.advance(Duration.ofDays(365))

            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(phone)
            later(Duration.ofMinutes(1))
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.KG)
            sync(tablet, phone)

            assertThat(weightUnit(phone)).isEqualTo(WeightUnit.KG)
            assertThat(weightUnit(tablet)).isEqualTo(WeightUnit.KG)
        }
}
