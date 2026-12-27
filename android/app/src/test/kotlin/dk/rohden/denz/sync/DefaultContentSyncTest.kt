package dk.rohden.denz.sync

import android.app.Activity
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.auth.data.LocalDataDetector
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRow
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.portable.data.DefaultVisibility
import dk.rohden.denz.testing.DEFAULT_COUNTS
import dk.rohden.denz.testing.EMAIL
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.meResponse
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

/** The default content on two devices, and what it means for signing in. */
@RunWith(RobolectricTestRunner::class)
class DefaultContentSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phoneDevice: SyncDevice
    private lateinit var tabletDevice: SyncDevice
    private lateinit var phone: SyncedLibrary
    private lateinit var tablet: SyncedLibrary

    @Before
    fun open() {
        phoneDevice = SyncDevice(folder.root.resolve("phone"), server)
        tabletDevice = SyncDevice(folder.root.resolve("tablet"), server)
        phone = SyncedLibrary(phoneDevice)
        tablet = SyncedLibrary(tabletDevice)
    }

    @After
    fun close() {
        tabletDevice.close()
        phoneDevice.close()
    }

    @Test
    fun devicesSeededOfflineEndWithOneRowPerDefaultItemAndUploadNothing() =
        runTest {
            phone.seed()
            later()
            tablet.seed()
            phoneDevice.signIn()
            tabletDevice.signIn()

            sync(phone, tablet, phone)

            assertThat(server.pushes).isEmpty()
            assertThat(server.rows()).isEmpty()
            listOf(phone, tablet).forEach {
                it.assertOneRowPerDefaultItem()
                assertThat(
                    it.muscleGroups
                        .observe()
                        .first()
                        .size,
                ).isEqualTo(DEFAULT_COUNTS.getValue("muscle_group"))
                assertThat(
                    it.equipment
                        .observe()
                        .first()
                        .size,
                ).isEqualTo(DEFAULT_COUNTS.getValue("equipment"))
                assertThat(
                    it.variations
                        .observe()
                        .first()
                        .size,
                ).isEqualTo(DEFAULT_COUNTS.getValue("variation"))
                assertThat(it.library().exercises.size).isEqualTo(DEFAULT_COUNTS.getValue("exercise"))
            }
        }

    @Test
    fun editedDefaultItemsMergeIntoOneWhenTheEditingDeviceSyncsFirst() = editedOnBoth(phoneFirst = true)

    @Test
    fun editedDefaultItemsMergeIntoOneWhenTheOtherDeviceSyncsFirst() = editedOnBoth(phoneFirst = false)

    private fun editedOnBoth(phoneFirst: Boolean) =
        runTest {
            phone.seed()
            tablet.seed()
            later()
            phone.muscleGroups.saveName(defaultId("quads"), "Quadriceps", 48)
            phone.muscleGroups.setRecoveryHours(defaultId("quads"), 72)
            phone.exercises.setCooldown(exerciseId("chest_press"), 180)
            phone.await()
            tablet.equipment.setDefaultIncrement(equipmentId("dumbbell"), 2.5)
            tablet.variations.saveName(variationId("eccentric"), "Negative")
            tablet.await()
            assertThat(tablet.variations.items.delete(variationId("paused"))).isTrue()
            assertThat(tablet.exercises.delete(exerciseId("crunch"))).isNotNull()
            later()
            phoneDevice.signIn()
            tabletDevice.signIn()

            if (phoneFirst) sync(phone, tablet, phone) else sync(tablet, phone, tablet)

            listOf(phone, tablet).forEach {
                it.assertOneRowPerDefaultItem()
                assertThat(it.muscleGroup(defaultId("quads"))?.name).isEqualTo("Quadriceps")
                assertThat(it.muscleGroup(defaultId("quads"))?.recoveryHours).isEqualTo(72)
                assertThat(it.equipmentType(equipmentId("dumbbell"))?.defaultIncrementKg).isEqualTo(2.5)
                assertThat(it.variation(variationId("eccentric"))?.name).isEqualTo("Negative")
                assertThat(it.variation(variationId("paused"))).isNull()
                assertThat(it.exercise(exerciseId("chest_press")).cooldownSeconds).isEqualTo(180)
                assertThat(it.library().exercises.map { exercise -> exercise.id }).doesNotContain(exerciseId("crunch"))
            }
            assertThat(server.rows().map { it.id }).containsExactlyInAnyOrder(
                defaultId("quads"),
                exerciseId("chest_press"),
                equipmentId("dumbbell"),
                variationId("eccentric"),
                variationId("paused"),
                exerciseId("crunch"),
                optionId("crunch", "bodyweight", "bodyweight"),
            )
        }

    @Test
    fun anEditOnOneDeviceWinsOverTheUntouchedDefaultOfAFreshInstall() =
        runTest {
            phone.seed()
            phoneDevice.signIn()
            later()
            phone.exercises.setCooldown(exerciseId("chest_press"), 180)
            phone.await()
            sync(phone)

            later()
            tablet.seed()
            tabletDevice.signIn()
            sync(tablet, phone)

            listOf(phone, tablet).forEach {
                assertThat(it.exercise(exerciseId("chest_press")).cooldownSeconds).isEqualTo(180)
                it.assertOneRowPerDefaultItem()
            }
        }

    @Test
    fun aDeletedDefaultIsGoneFromTheDeviceThatHadItUntouched() =
        runTest {
            phone.seed()
            tablet.seed()
            phoneDevice.signIn()
            tabletDevice.signIn()
            later()
            assertThat(phone.exercises.delete(exerciseId("crunch"))).isNotNull()
            later()

            sync(phone, tablet)

            assertThat(tablet.library().exercises.map { it.id }).doesNotContain(exerciseId("crunch"))
            tablet.assertOneRowPerDefaultItem()
        }

    @Test
    fun untouchedDefaultContentDoesNotAskBeforeUsingTheCloudData() =
        runTest {
            phone.seed()
            assertThat(detector(phoneDevice).hasLocalData()).isFalse()

            phoneDevice.signInToAccountWithData()

            assertThat(phoneDevice.fixture.repository.state.value).isEqualTo(AccountState.SignedIn(EMAIL))
        }

    @Test
    fun anEditedDefaultExerciseIsLocalDataAtSignIn() =
        runTest {
            phone.seed()
            later()
            phone.exercises.setCooldown(exerciseId("chest_press"), 180)
            phone.await()

            phoneDevice.signInToAccountWithData()

            assertThat(phoneDevice.fixture.repository.state.value).isInstanceOf<AccountState.Deciding>()
        }

    @Test
    fun theDefaultContentComesBackAfterSigningOutAndRemovingTheData() =
        runTest {
            phone.seed()
            phoneDevice.signIn()
            later()
            assertThat(phone.variations.items.delete(variationId("paused"))).isTrue()
            phoneDevice.fixture.online = false

            phoneDevice.fixture.repository.signOut(removeData = true)
            phoneDevice.fixture.awaitState(AccountState.SignedOut)
            phone.await()

            phone.assertOneRowPerDefaultItem()
            assertThat(phone.variation(variationId("paused"))).isNotNull()
            assertThat(phone.library().exercises.size).isEqualTo(DEFAULT_COUNTS.getValue("exercise"))
            assertThat(detector(phoneDevice).hasLocalData()).isFalse()
        }

    @Test
    fun usingTheCloudDataSeedsAgainAndKeepsWhatTheAccountDeletedDeleted() =
        runTest {
            phone.seed()
            phoneDevice.signIn()
            later()
            assertThat(phone.exercises.delete(exerciseId("crunch"))).isNotNull()
            assertThat(phone.variations.items.delete(variationId("paused"))).isTrue()
            later()
            sync(phone)
            tablet.seed()
            tablet.exercises.setCooldown(exerciseId("chest_press"), 180)
            tablet.await()

            tabletDevice.signInUsingCloudData()
            tablet.await()

            // Offered again by the wipe; the account's deletions have not arrived yet.
            tablet.assertOneRowPerDefaultItem()
            assertThat(tablet.library().exercises.size).isEqualTo(DEFAULT_COUNTS.getValue("exercise"))
            assertThat(tablet.exercise(exerciseId("chest_press")).cooldownSeconds).isEqualTo(90)

            sync(tablet)

            tablet.assertOneRowPerDefaultItem()
            assertThat(tablet.library().exercises.map { it.id }).doesNotContain(exerciseId("crunch"))
            assertThat(tablet.variation(variationId("paused"))).isNull()
            assertThat(tablet.library().exercises.size).isEqualTo(DEFAULT_COUNTS.getValue("exercise") - 1)
        }

    @Test
    fun hidingTheDefaultExercisesOnThePhoneHidesThemOnTheTablet() =
        runTest {
            phone.seed()
            tablet.seed()
            phoneDevice.signIn()
            tabletDevice.signIn()
            later()

            phone.defaults.setShowDefaultExercises(false)
            phone.defaults.setShowDefaultPrograms(false)
            phone.await()
            sync(phone, tablet)

            val stored =
                checkNotNull(
                    tabletDevice.fixture.database
                        .userPreferencesDao()
                        .findLive(),
                )
            assertThat(stored.showDefaultExercises).isFalse()
            assertThat(stored.showDefaultPrograms).isFalse()
            assertThat(
                tablet.exercises
                    .observeChoosable()
                    .first()
                    .exercises,
            ).isEmpty()
            assertThat(tablet.library().exercises.size).isEqualTo(DEFAULT_COUNTS.getValue("exercise"))
        }

    @Test
    fun theDefaultsCanBeHiddenOnARowPulledFromAnOlderVersionWithoutTheFields() =
        runTest {
            server.store(
                SyncRow(
                    type = "user_preferences",
                    id = "self",
                    createdAt = serverClock.millis(),
                    deletedAt = null,
                    fields = mapOf("weight_unit" to SyncField("lb", serverClock.millis())),
                ),
            )
            val dao = tabletDevice.fixture.database.userPreferencesDao()
            tabletDevice.signIn()
            // A device that has no preferences row takes the pulled one as it is.
            tabletDevice.fixture.database.openHelper.writableDatabase
                .execSQL("DELETE FROM user_preferences")
            later()
            sync(tablet)
            val pulled = checkNotNull(dao.findLive())
            assertThat(pulled.showDefaultExercises).isFalse()
            assertThat(pulled.showDefaultExercisesChangedAt).isEqualTo(Instant.EPOCH)

            tablet.defaults.setShowDefaultExercises(false)
            tablet.defaults.setShowDefaultPrograms(false)
            tablet.await()

            val stored = checkNotNull(dao.findLive())
            assertThat(stored.showDefaultExercisesChangedAt).isNotEqualTo(Instant.EPOCH)
            assertThat(stored.showDefaultProgramsChangedAt).isNotEqualTo(Instant.EPOCH)
            assertThat(tablet.defaults.observeVisibility().first()).isEqualTo(DefaultVisibility(false, false))
            later()
            sync(tablet)
            assertThat(
                server
                    .row("user_preferences")!!
                    .fields
                    .getValue("show_default_exercises")
                    .v,
            ).isEqualTo(false)
        }

    @Test
    fun aValueFromTheMigrationNeverOverridesTheOtherDeviceWhenItSyncsFirst() = migratedValue(migratedFirst = true)

    @Test
    fun aValueFromTheMigrationNeverOverridesTheOtherDeviceWhenItSyncsLast() = migratedValue(migratedFirst = false)

    private fun migratedValue(migratedFirst: Boolean) =
        runTest {
            phoneDevice.signIn()
            tabletDevice.signIn()
            later()
            phone.defaults.setShowDefaultExercises(false)
            phone.await()
            // As the database migration leaves the row: shown, never chosen, and here with something to upload.
            val dao = tabletDevice.fixture.database.userPreferencesDao()
            val row = checkNotNull(dao.findLive())
            later()
            dao.update(
                row.copy(
                    showDefaultExercisesChangedAt = Instant.EPOCH,
                    showDefaultProgramsChangedAt = Instant.EPOCH,
                    localRevision = row.localRevision + 1,
                ),
            )
            tabletDevice.fixture.preferences.setWeightUnit(WeightUnit.LB)

            if (migratedFirst) sync(tablet, phone, tablet) else sync(phone, tablet, phone)

            listOf(phoneDevice, tabletDevice).forEach {
                val stored =
                    checkNotNull(
                        it.fixture.database
                            .userPreferencesDao()
                            .findLive(),
                    )
                assertThat(stored.showDefaultExercises).isFalse()
                assertThat(stored.showDefaultPrograms).isTrue()
            }
        }

    @Test
    fun restoringOnADeviceThatHasNotReceivedADeletionEndsWithItDeletedOnBoth() =
        runTest {
            phone.seed()
            tablet.seed()
            phoneDevice.signIn()
            tabletDevice.signIn()
            later()
            tablet.exercises.setArchived(exerciseId("crunch"), true)
            tablet.await()
            later()
            assertThat(phone.exercises.delete(exerciseId("crunch"))).isNotNull()
            later()
            sync(phone)

            assertThat(tablet.defaults.restore()).isNotNull()
            assertThat(tablet.exercise(exerciseId("crunch")).archived).isFalse()
            later()
            sync(tablet, phone)

            listOf(phone, tablet).forEach {
                val crunch =
                    it.device.fixture.database
                        .exerciseDao()
                        .findByIdIncludingDeleted(exerciseId("crunch"))
                assertThat(crunch?.deletedAt).isNotNull()
                it.assertOneRowPerDefaultItem()
            }
        }

    private suspend fun detector(device: SyncDevice) = LocalDataDetector(device.fixture.database, Dispatchers.IO)

    private suspend fun SyncDevice.signInToAccountWithData() {
        fixture.me.answer = { meResponse(hasCloudData = true) }
        fixture.repository.signIn(Activity())
        fixture.repository.state.first { it is AccountState.SignedIn || it is AccountState.Deciding }
    }

    private fun later() = later(serverClock, phoneDevice, tabletDevice)

    private suspend fun sync(vararg libraries: SyncedLibrary) = syncAll(*libraries.map { it.device }.toTypedArray())
}
