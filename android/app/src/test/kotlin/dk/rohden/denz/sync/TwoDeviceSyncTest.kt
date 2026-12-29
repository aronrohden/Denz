package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.noteId
import dk.rohden.denz.testing.noteType
import dk.rohden.denz.testing.registryWithNotes
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

/** The scenarios of the `data-sync` spec that need two devices. */
@RunWith(RobolectricTestRunner::class)
class TwoDeviceSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: SyncDevice
    private lateinit var tablet: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
    }

    @After
    fun close() {
        tablet.close()
        phone.close()
    }

    @Test
    fun aNewlyRegisteredProgramRunSyncsItsChosenStartDateToAnotherDevice() =
        runTest {
            signInBoth()
            val writer =
                PlanWriter(
                    phone.fixture.database,
                    phone.fixture.queue,
                    phone.clock,
                    IdGenerator { UUID.randomUUID().toString() },
                )
            val programId = checkNotNull(writer.createBlank("Strength").await())
            val startDay = LocalDate.of(2026, 12, 25)
            assertThat(writer.start(programId, startDay).await()).isEqualTo(true)

            sync(phone, tablet)

            val phoneRun =
                phone.fixture.database
                    .programRunDao()
                    .findLiveForProgram(programId)
                    .single()
            val tabletRun =
                tablet.fixture.database
                    .programRunDao()
                    .findLiveForProgram(programId)
                    .single()
            assertThat(tabletRun.id to tabletRun.startDay).isEqualTo(phoneRun.id to startDay.toEpochDay())
            assertThat(server.row("program_run", phoneRun.id)).isNotNull()
        }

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
            assertThat(
                server.row("user_preferences")!!.fields.keys,
            ).isEqualTo(
                setOf(
                    "weight_unit",
                    "distance_unit",
                    "pb_min_reps_default",
                    "recovery_mode",
                    "cross_program_recovery",
                    "show_default_exercises",
                    "show_default_programs",
                    "default_gym_id",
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

    @Test
    fun anOlderVersionEditingARowDoesNotEraseAFieldItDoesNotKnow() =
        runTest {
            signInBoth()
            later()
            phone.fixture.preferences.setDistanceUnit(DistanceUnit.MI)
            sync(phone)
            val newer = server.row("user_preferences")!!
            server.store(newer.copy(fields = mapOf("plate_colour" to SyncField("red", serverClock.millis()))))

            later()
            sync(tablet)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(tablet)

            val stored = server.row("user_preferences")!!
            assertThat(stored.fields.getValue("plate_colour").v).isEqualTo("red")
            assertThat(stored.fields.getValue("weight_unit").v).isEqualTo("lb")
            assertThat(
                tablet.fixture.database
                    .syncStateDao()
                    .rejections(),
            ).isEmpty()
        }

    @Test
    fun aTypeSkippedByAnOlderVersionArrivesAfterTheUpdate() =
        runTest {
            signInBoth()
            phone.createNoteTable()
            phone.registry = registryWithNotes
            tablet.createNoteTable()
            later()
            phone.addNote(1, "Squat")
            sync(phone, tablet)
            assertThat(tablet.note(1)).isNull()

            tablet.registry = registryWithNotes
            sync(tablet)

            assertThat(
                tablet
                    .note(1)
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("Squat")
            assertThat(tablet.note(1)?.isDirty).isEqualTo(false)
        }

    // The documented steps for a new synced type: its table, a registry entry and the two-device harness.
    @Test
    fun aNewlyRegisteredTypeSyncsThroughTheHarness() =
        runTest {
            signInBoth()
            listOf(phone, tablet).forEach {
                it.createNoteTable()
                it.registry = registryWithNotes
            }
            later()
            phone.addNote(1, "Bench")

            sync(phone, tablet)

            val received = tablet.note(1)
            assertThat(received).isNotNull()
            assertThat(received?.fields).isEqualTo(phone.note(1)?.fields)
            assertThat(
                server
                    .row(noteType.code, noteId(1))
                    ?.fields
                    ?.get("title")
                    ?.v,
            ).isEqualTo("Bench")
        }

    @Test
    fun aRunWithNothingToSyncSendsOneRequestAndChangesNothing() =
        runTest {
            signInBoth()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            sync(phone, phone)
            val before = phone.fixture.userData()
            val storedRows = server.rows()
            val requests = server.requests.size

            sync(phone)

            assertThat(server.requests.drop(requests).map { it.pushed }).isEqualTo(listOf(null))
            assertThat(phone.fixture.userData()).isEqualTo(before)
            assertThat(server.rows()).isEqualTo(storedRows)
        }

    @Test
    fun anUntouchedDeviceUploadsNothing() =
        runTest {
            phone.signIn()

            sync(phone)

            assertThat(server.pushes).isEmpty()
            assertThat(server.rows()).isEmpty()
        }

    @Test
    fun dataOfADeviceUsedWithAnotherAccountIsAllUploadedToIt() =
        runTest {
            phone.signIn()
            phone.fixture.localUser.setDisplayName("Aron")
            sync(phone)
            val previous = server.rows(ACCOUNT_ID)
            phone.signOutKeepingData()

            later()
            phone.signIn("account-b")
            sync(phone)

            assertThat(
                server
                    .row("user_profile", accountId = "account-b")
                    ?.fields
                    ?.get("display_name")
                    ?.v,
            ).isEqualTo("Aron")
            assertThat(server.rows(ACCOUNT_ID)).isEqualTo(previous)
            assertThat(
                phone.fixture.database
                    .syncStateDao()
                    .find()
                    ?.accountId,
            ).isEqualTo("account-b")
        }

    private fun differentFields(phoneFirst: Boolean) =
        runTest {
            signInBoth()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)

            syncInOrder(phone, tablet, phoneFirst)

            listOf(phone, tablet).forEach {
                assertThat(it.name()).isEqualTo("Aron")
                assertThat(weightUnit(it)).isEqualTo(WeightUnit.LB)
            }
        }

    private fun sameField(earlierFirst: Boolean) =
        runTest {
            signInBoth()
            later()
            // Both start from kg, so the phone's choice of lb and the tablet's back to kg are two edits.
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(tablet, phone)
            phone.fixture.preferences.setWeightUnit(WeightUnit.KG)
            sync(phone, tablet)
            later()
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            tablet.clock.advance(Duration.ofMinutes(5))
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.KG)
            serverClock.advance(Duration.ofMinutes(5))

            syncInOrder(phone, tablet, earlierFirst)

            assertThat(weightUnit(phone)).isEqualTo(WeightUnit.KG)
            assertThat(weightUnit(tablet)).isEqualTo(WeightUnit.KG)
        }

    private suspend fun syncInOrder(
        first: SyncDevice,
        second: SyncDevice,
        firstFirst: Boolean,
    ) {
        if (firstFirst) sync(first, second, first) else sync(second, first, second)
    }

    // Both link while untouched, so neither has anything to upload yet.
    private suspend fun signInBoth() {
        phone.signIn()
        tablet.signIn()
        sync(phone, tablet)
    }

    private fun later(duration: Duration = Duration.ofSeconds(10)) {
        listOf(phone.clock, tablet.clock, serverClock).forEach { it.advance(duration) }
    }

    private suspend fun sync(vararg devices: SyncDevice) {
        devices.forEach { assertThat(it.sync()).isEqualTo(SyncOutcome.SUCCESS) }
    }

    private suspend fun weightUnit(device: SyncDevice): WeightUnit? =
        device.fixture
            .userData()
            .second
            ?.weightUnit
}
