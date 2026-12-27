package dk.rohden.denz.auth.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.device.ThemePreference
import dk.rohden.denz.data.masterdata.EquipmentEntity
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.ExerciseEquipmentOptionEntity
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.masterdata.VariationEntity
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.portable.data.ImportResult
import dk.rohden.denz.sync.data.SyncRejectionEntity
import dk.rohden.denz.sync.data.SyncStateEntity
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.ownExerciseFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class LocalDataDetectorTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val database =
        Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DenzDatabase::class.java).build()
    private val clock = Clock.fixed(Instant.parse("2026-12-15T08:00:00Z"), ZoneOffset.UTC)
    private val ids = AtomicInteger()
    private val localUser = LocalUserRepository(database, clock, IdGenerator { "detector-${ids.incrementAndGet()}" })
    private val preferences = UserPreferencesRepository(database, localUser, clock)
    private val detector = LocalDataDetector(database, Dispatchers.IO)

    @Before
    fun createLocalUser() = runBlocking(Dispatchers.IO) { localUser.ensureLocalUser() }

    @After
    fun closeDatabase() = database.close()

    @Test
    fun aFreshInstallHasNoLocalData() =
        runBlocking {
            assertThat(detector.hasLocalData()).isFalse()
        }

    @Test
    fun aSetNameIsLocalData() =
        runBlocking(Dispatchers.IO) {
            localUser.setDisplayName("Aron")

            assertThat(detector.hasLocalData()).isTrue()
        }

    @Test
    fun aUnitChangedAndChangedBackIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val original = checkNotNull(database.userPreferencesDao().findLive()).weightUnit
            preferences.setWeightUnit(WeightUnit.entries.first { it.code != original })
            preferences.setWeightUnit(WeightUnit.entries.first { it.code == original })

            assertThat(checkNotNull(database.userPreferencesDao().findLive()).weightUnit).isEqualTo(original)
            assertThat(detector.hasLocalData()).isTrue()
        }

    @Test
    fun aTombstoneIsLocalDataEvenAtItsFirstRevision() =
        runBlocking(Dispatchers.IO) {
            val profile = checkNotNull(database.userProfileDao().findLive())
            database.userProfileDao().update(profile.copy(deletedAt = clock.instant()))

            assertThat(detector.hasLocalData()).isTrue()
        }

    @Test
    fun themeAndWelcomeCardAreNotLocalData() =
        runBlocking(Dispatchers.IO) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            try {
                val device =
                    DevicePreferencesRepository(
                        PreferenceDataStoreFactory.create(scope = scope) {
                            File(temporaryFolder.root, "device.preferences_pb")
                        },
                    )
                device.setTheme(ThemePreference.DARK)
                device.setWelcomeCardHandled(true)

                assertThat(detector.hasLocalData()).isFalse()
            } finally {
                scope.cancel()
            }
        }

    @Test
    fun syncBookkeepingIsNotLocalData() =
        runBlocking(Dispatchers.IO) {
            val sync = database.syncStateDao()
            sync.save(SyncStateEntity(accountId = "account", boundAt = 1, cursor = "page", registryHash = "hash"))
            sync.reject(SyncRejectionEntity("user_profile", "id", 2, "invalid_value", "version", 1))

            assertThat(detector.hasLocalData()).isFalse()
        }

    @Test
    fun aRecordInATableNobodyRegisteredIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val sql = database.openHelper.writableDatabase
            sql.execSQL("CREATE TABLE later_feature (id TEXT NOT NULL PRIMARY KEY)")
            assertThat(detector.hasLocalData()).isFalse()

            sql.execSQL("INSERT INTO later_feature (id) VALUES ('record')")

            assertThat(detector.hasLocalData()).isTrue()
        }

    @Test
    fun untouchedStarterMuscleGroupsAreNotLocalData() =
        runBlocking(Dispatchers.IO) {
            database.muscleGroupDao().insert(listOf(starterGroup()))

            assertThat(detector.hasLocalData()).isFalse()
        }

    @Test
    fun anEditedArchivedOrDeletedStarterGroupAndAnOwnGroupAreLocalData() =
        runBlocking(Dispatchers.IO) {
            val starter = starterGroup()
            database.muscleGroupDao().insert(listOf(starter))
            listOf(
                starter.copy(name = "Pectorals", localRevision = 2),
                starter.copy(archived = true, localRevision = 2),
                starter.copy(deletedAt = clock.instant()),
                starter.copy(defaultKey = null),
            ).forEach {
                database.muscleGroupDao().update(it)

                assertThat(detector.hasLocalData(), name = it.toString()).isTrue()
            }
        }

    private fun starterGroup() =
        MuscleGroupEntity(
            id = "chest",
            createdAt = clock.instant(),
            updatedAt = clock.instant(),
            deletedAt = null,
            localRevision = 1,
            name = "Chest",
            nameChangedAt = Instant.EPOCH,
            recoverySeconds = 172_800.0,
            recoverySecondsChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = "muscle.chest",
            defaultKeyChangedAt = Instant.EPOCH,
        )

    @Test
    fun untouchedStarterEquipmentAndVariationsAreNotLocalData() =
        runBlocking(Dispatchers.IO) {
            database.equipmentDao().insert(listOf(starterEquipment()))
            database.variationDao().insert(listOf(starterVariation()))

            assertThat(detector.hasLocalData()).isFalse()
        }

    @Test
    fun anEditedArchivedDeletedOrOwnEquipmentTypeIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val starter = starterEquipment()
            database.equipmentDao().insert(listOf(starter))
            listOf(
                starter.copy(defaultIncrementKg = 1.0, localRevision = 2),
                starter.copy(archived = true, localRevision = 2),
                starter.copy(deletedAt = clock.instant()),
                starter.copy(defaultKey = null),
            ).forEach {
                database.equipmentDao().update(it)

                assertThat(detector.hasLocalData(), name = it.toString()).isTrue()
            }
        }

    @Test
    fun aRenamedArchivedDeletedOrOwnVariationIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val starter = starterVariation()
            database.variationDao().insert(listOf(starter))
            listOf(
                starter.copy(name = "Negative", localRevision = 2),
                starter.copy(archived = true, localRevision = 2),
                starter.copy(deletedAt = clock.instant()),
                starter.copy(defaultKey = null),
            ).forEach {
                database.variationDao().update(it)

                assertThat(detector.hasLocalData(), name = it.toString()).isTrue()
            }
        }

    private fun starterEquipment() =
        EquipmentEntity(
            id = "cable",
            createdAt = clock.instant(),
            updatedAt = clock.instant(),
            deletedAt = null,
            localRevision = 1,
            name = "Cable",
            nameChangedAt = Instant.EPOCH,
            defaultConvention = "stack",
            defaultConventionChangedAt = Instant.EPOCH,
            defaultIncrementKg = 5.0,
            defaultIncrementKgChangedAt = Instant.EPOCH,
            showInName = true,
            showInNameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = "equipment.cable",
            defaultKeyChangedAt = Instant.EPOCH,
        )

    private fun starterVariation() =
        VariationEntity(
            id = "eccentric",
            createdAt = clock.instant(),
            updatedAt = clock.instant(),
            deletedAt = null,
            localRevision = 1,
            name = "Eccentric",
            nameChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = "variation.eccentric",
            defaultKeyChangedAt = Instant.EPOCH,
        )

    @Test
    fun untouchedStarterExercisesAndOptionsAreNotLocalData() =
        runBlocking(Dispatchers.IO) {
            database.exerciseDao().insert(listOf(starterExercise()))
            database.exerciseOptionDao().insert(listOf(starterOption()))

            assertThat(detector.hasLocalData()).isFalse()
        }

    @Test
    fun anEditedArchivedDeletedOrOwnExerciseIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val starter = starterExercise()
            database.exerciseDao().insert(listOf(starter))
            listOf(
                starter.copy(cooldownSeconds = 180.0, localRevision = 2),
                starter.copy(archived = true, localRevision = 2),
                starter.copy(deletedAt = clock.instant()),
                starter.copy(defaultKey = null),
            ).forEach {
                database.exerciseDao().update(it)

                assertThat(detector.hasLocalData(), name = it.toString()).isTrue()
            }
        }

    @Test
    fun anEditedArchivedDeletedOrOwnOptionIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val starter = starterOption()
            database.exerciseOptionDao().insert(listOf(starter))
            listOf(
                starter.copy(pbMinReps = 8, localRevision = 2),
                starter.copy(archived = true, localRevision = 2),
                starter.copy(deletedAt = clock.instant()),
                starter.copy(defaultKey = null),
            ).forEach {
                database.exerciseOptionDao().update(it)

                assertThat(detector.hasLocalData(), name = it.toString()).isTrue()
            }
        }

    private fun starterExercise() =
        ExerciseEntity(
            id = "crunch",
            createdAt = clock.instant(),
            updatedAt = clock.instant(),
            deletedAt = null,
            localRevision = 1,
            movement = "Crunch",
            movementChangedAt = Instant.EPOCH,
            variation1Id = null,
            variation1IdChangedAt = Instant.EPOCH,
            variation2Id = null,
            variation2IdChangedAt = Instant.EPOCH,
            alsoKnownAs = null,
            alsoKnownAsChangedAt = Instant.EPOCH,
            icon = null,
            iconChangedAt = Instant.EPOCH,
            trackingType = "reps",
            trackingTypeChangedAt = Instant.EPOCH,
            primaryMuscleId = null,
            primaryMuscleIdChangedAt = Instant.EPOCH,
            secondaryMuscleId = null,
            secondaryMuscleIdChangedAt = Instant.EPOCH,
            tertiaryMuscleId = null,
            tertiaryMuscleIdChangedAt = Instant.EPOCH,
            cooldownSeconds = 90.0,
            cooldownSecondsChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = "exercise.crunch",
            defaultKeyChangedAt = Instant.EPOCH,
        )

    private fun starterOption() =
        ExerciseEquipmentOptionEntity(
            id = "crunch-bodyweight",
            createdAt = clock.instant(),
            updatedAt = clock.instant(),
            deletedAt = null,
            localRevision = 1,
            exerciseId = "crunch",
            exerciseIdChangedAt = Instant.EPOCH,
            equipmentId = "bodyweight",
            equipmentIdChangedAt = Instant.EPOCH,
            convention = "bodyweight",
            conventionChangedAt = Instant.EPOCH,
            position = 0,
            positionChangedAt = Instant.EPOCH,
            pbMinReps = null,
            pbMinRepsChangedAt = Instant.EPOCH,
            pbMinDistanceM = null,
            pbMinDistanceMChangedAt = Instant.EPOCH,
            archived = false,
            archivedChangedAt = Instant.EPOCH,
            defaultKey = "option.crunch.bodyweight.bodyweight",
            defaultKeyChangedAt = Instant.EPOCH,
        )

    @Test
    fun theFullDefaultContentOfAFreshInstallIsNotLocalData() =
        runBlocking(Dispatchers.IO) {
            MasterDataFixture().use { library ->
                library.seed()

                assertThat(LocalDataDetector(library.database, Dispatchers.IO).hasLocalData()).isFalse()
            }
        }

    @Test
    fun anyChangeToTheDefaultContentOrAnOwnOrImportedItemIsLocalData() =
        runBlocking(Dispatchers.IO) {
            val changes =
                mapOf<String, suspend MasterDataFixture.() -> Unit>(
                    "edited" to { exerciseRepository.setCooldown(MasterDataFixture.exerciseId("chest_press"), 180) },
                    "archived" to {
                        equipmentRepository.items.setArchived(MasterDataFixture.equipmentId("cable"), true)
                    },
                    "deleted" to { checkNotNull(exerciseRepository.delete(MasterDataFixture.exerciseId("crunch"))) },
                    "deleted named item" to {
                        check(variationRepository.items.delete(MasterDataFixture.variationId("paused")))
                    },
                    "imported item" to {
                        val plan = importing.planner.plan(accepted(ownExerciseFile()))
                        check(importing.writer.write(plan) is ImportResult.Saved)
                    },
                    "own item" to { variationRepository.saveName("own", "Deficit") },
                )

            changes.forEach { (name, change) ->
                MasterDataFixture().use { library ->
                    library.seed()

                    library.change()
                    library.awaitWrites()

                    val detector = LocalDataDetector(library.database, Dispatchers.IO)
                    assertThat(detector.hasLocalData(), name = name).isTrue()
                }
            }
        }

    @Test
    fun everyOverrideNamesATableOfTheExportedSchema() {
        val schema =
            File("schemas/dk.rohden.denz.data.db.DenzDatabase/${database.openHelper.readableDatabase.version}.json")

        assertThat(missingTables(LocalDataDetector.overrides.keys, schema.readText())).isEmpty()
    }

    @Test
    fun anOverrideNamingAMissingTableIsReported() {
        val schema = File("schemas/dk.rohden.denz.data.db.DenzDatabase/1.json").readText()

        assertThat(missingTables(setOf("user_profile", "user_profiles"), schema)).isEqualTo(listOf("user_profiles"))
    }

    private fun missingTables(
        overridden: Set<String>,
        schemaText: String,
    ): List<String> {
        val entities = JSONObject(schemaText).getJSONObject("database").getJSONArray("entities")
        val tables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }.toSet()
        return overridden.filterNot { it in tables }
    }
}
