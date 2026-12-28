package dk.rohden.denz.portable.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.NewExercise
import dk.rohden.denz.data.masterdata.NewOption
import dk.rohden.denz.data.masterdata.newGroup
import dk.rohden.denz.domain.exercise.HintCandidates
import dk.rohden.denz.domain.exercise.HintedExercise
import dk.rohden.denz.domain.exercise.NamingHint
import dk.rohden.denz.domain.exercise.WeightConvention.Known.PER_HAND
import dk.rohden.denz.domain.portable.EquipmentV1
import dk.rohden.denz.domain.portable.ExerciseV1
import dk.rohden.denz.domain.portable.MuscleGroupV1
import dk.rohden.denz.domain.portable.OlderFile
import dk.rohden.denz.domain.portable.OptionV1
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.RootV1
import dk.rohden.denz.domain.portable.SCHEMA_VERSION
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.VariationV1
import dk.rohden.denz.domain.portable.readPortableFile
import dk.rohden.denz.portable.data.ImportTarget
import dk.rohden.denz.testing.Importing
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.Instant

private fun sharedExercise(
    movement: String = "Landmine Press",
    muscles: List<MuscleGroupV1> = listOf(triceps(), serratus()),
    equipment: List<EquipmentV1> = listOf(barbell()),
    variations: List<VariationV1> = emptyList(),
    defaultKey: String? = null,
) = PortableFileV3(
    format = "denz.share",
    schemaVersion = SCHEMA_VERSION,
    root = RootV1("exercise", "x1"),
    muscleGroups = muscles,
    equipment = equipment,
    variations = variations,
    exercises =
        listOf(
            ExerciseV1(
                ref = "x1",
                defaultKey = defaultKey,
                movement = movement,
                variations = variations.map { it.ref },
                trackingType = "reps_weight",
                muscles = muscles.map { it.ref },
                cooldownSeconds = 90,
                options = equipment.map { OptionV1(it.ref, "total_incl_bar") },
            ),
        ),
)

private fun triceps() = MuscleGroupV1("m1", "muscle.triceps", "Triceps", 172_800)

private fun serratus(
    name: String = "Serratus",
    recoverySeconds: Int = 86_400,
    defaultKey: String? = null,
) = MuscleGroupV1("m2", defaultKey, name, recoverySeconds)

private fun barbell(
    name: String = "Barbell",
    defaultKey: String? = "equipment.barbell",
) = EquipmentV1("q1", defaultKey, name, "total_incl_bar", 2.5, true)

/** A section of its own that runs after the muscle groups and before everything else is saved. */
private class AfterMuscleGroups(
    private val whenSaving: suspend () -> Unit,
) : UnitHandler {
    var planned: Set<String> = emptySet()

    override val order = 0
    override val countLabel = 7

    override suspend fun plan(
        file: PortableFileV3,
        planned: Map<String, PlannedRow>,
        needed: Set<String>,
        target: ImportTarget?,
    ): SectionPlan {
        this.planned = planned.keys.toSet()
        return SectionPlan(emptyMap(), emptySet(), listOf("fake-1", "fake-2"), insert = { whenSaving() })
    }

    override suspend fun isLive(id: String) = true

    override suspend fun delete(
        ids: List<String>,
        now: Instant,
    ) = Unit
}

@RunWith(RobolectricTestRunner::class)
class ImportTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    private fun plan(
        file: PortableFileV3,
        importing: Importing = data.importing,
    ): ImportPlan = runBlocking(Dispatchers.IO) { importing.planner.plan(accepted(file)) }

    private fun write(
        plan: ImportPlan,
        importing: Importing = data.importing,
    ): ImportResult = runBlocking(Dispatchers.IO) { importing.writer.write(plan) }

    private fun import(file: PortableFileV3): ImportReceipt = (write(plan(file)) as ImportResult.Saved).receipt

    @Test
    fun newItemsOfOneFileWithTheSameNameAreAddedOnce() {
        val muscles = listOf(serratus(), serratus(name = "serratus ").copy(ref = "m3"))

        val plan = plan(sharedExercise(muscles = muscles))
        write(plan)

        assertThat(
            plan.sections
                .getValue("muscle_group")
                .created.size,
        ).isEqualTo(1)
        val stored = data.stored().filter { it.name.trim().equals("serratus", ignoreCase = true) }.single()
        assertThat(stored.name).isEqualTo("Serratus")
        val exercise = data.storedExercises().single { it.movement == "Landmine Press" }
        assertThat(exercise.primaryMuscleId).isEqualTo(stored.id)
        assertThat(exercise.secondaryMuscleId).isNull()
    }

    private fun importing(others: Map<String, UnitHandler>) =
        Importing(
            data.database,
            data.queue,
            data.clock,
            data.exerciseRepository,
            data.importer(),
            data.ids,
            others,
        )

    private fun exercisesCalled(movement: String) = data.storedExercises().filter { it.movement == movement }

    private fun groups(name: String) = data.stored().filter { it.name == name }

    private fun counts(vararg counts: Pair<String, Int>) =
        counts.map { (code, count) ->
            ItemCount(
                data.importing.handlers
                    .getValue(code)
                    .countLabel,
                count,
            )
        }

    private fun everything() =
        listOf(
            data.stored(),
            data.storedEquipment(),
            data.storedVariations(),
            data.storedExercises(),
            data.storedOptions(),
        ).map { rows -> rows.toSet() }

    @Test
    fun thePreviewCountsWhatIsAddedAndWhatIsUsedAndSavesNothing() {
        val before = everything()

        val plan = plan(sharedExercise())

        assertThat(plan.root.name).isEqualTo("Landmine Press")
        assertThat(plan.adds).isEqualTo(counts("muscle_group" to 1, "exercise" to 1))
        assertThat(plan.uses).isEqualTo(counts("muscle_group" to 1, "equipment" to 1))
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun anImportIsSavedAsNewRowsThatAreMarkedForUpload() {
        val receipt = import(sharedExercise())

        val exercise = checkNotNull(data.exerciseRow(receipt.rootId))
        val group = groups("Serratus").single()
        val option = data.storedOptions().single { it.exerciseId == exercise.id }
        assertThat(exercise.movement).isEqualTo("Landmine Press")
        assertThat(exercise.primaryMuscleId).isEqualTo(defaultId("triceps"))
        assertThat(exercise.secondaryMuscleId).isEqualTo(group.id)
        assertThat(option.equipmentId).isEqualTo(equipmentId("barbell"))
        assertThat(group.recoverySeconds).isEqualTo(86_400.0)
        for (row in listOf(exercise, group, option)) {
            assertThat(row.createdAt).isEqualTo(MasterDataFixture.NOW)
            assertThat(row.localRevision).isEqualTo(1)
            assertThat(row.syncedRevision).isEqualTo(0)
            assertThat(row.deletedAt).isNull()
        }
        assertThat(exercise.movementChangedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(exercise.defaultKey).isNull()
        assertThat(group.defaultKey).isNull()
        assertThat(option.defaultKey).isNull()
        assertThat(
            data
                .library()
                .exercises
                .map { it.name.full }
                .contains("Landmine Press"),
        ).isTrue()
    }

    @Test
    fun theSameFileTwiceMakesASecondCopyThatHasTheDuplicateNameHint() {
        val first = import(sharedExercise())
        val second = import(sharedExercise())

        assertThat(second.rootId).isNotEqualTo(first.rootId)
        assertThat(
            exercisesCalled("Landmine Press").map { it.id },
        ).containsExactlyInAnyOrder(first.rootId, second.rootId)
        assertThat(groups("Serratus").size).isEqualTo(1)
        val others =
            data
                .library()
                .exercises
                .filter { it.id != second.rootId }
                .map { HintedExercise(it.name.full, it.movement, emptySet(), it.alternateNames) }
        assertThat(HintCandidates(others, emptyList(), emptyList()).hints("Landmine Press", emptySet()))
            .containsExactly(NamingHint.SameName)
    }

    @Test
    fun renamingTheCopyLeavesTheSendersExerciseAlone() {
        val sender = MasterDataFixture().apply { seed() }
        sender.addChestExercise("landmine", "Landmine Press")
        val file = runBlocking(Dispatchers.IO) { checkNotNull(sender.exerciseHandler.export("landmine")).file }

        val receipt = import(file)
        data.exerciseRepository.saveMovement(receipt.rootId, "Landmine Press (Ana)", NewExercise())
        data.awaitWrites()

        assertThat(data.exerciseRow(receipt.rootId)?.movement).isEqualTo("Landmine Press (Ana)")
        assertThat(sender.exerciseRow("landmine")?.movement).isEqualTo("Landmine Press")
        assertThat(receipt.rootId).isNotEqualTo("landmine")
        sender.close()
    }

    @Test
    fun aSharedExerciseKeepsItsPartsAndValuesOnTheReceiver() {
        val sender = MasterDataFixture().apply { seed() }
        sender.exerciseRepository.saveMovement(
            "incline",
            "Chest Press",
            NewExercise(
                variationIds = listOf(MasterDataFixture.variationId("incline")),
                alternateNames = listOf("Bench Press"),
                options = listOf(NewOption("o", equipmentId("dumbbell"), PER_HAND, 0, pbMinDistanceM = 1_500.0)),
            ),
        )
        sender.awaitWrites()
        sender.update(
            checkNotNull(sender.exerciseRow("incline"))
                .copy(alsoKnownAs = (1..7).joinToString(", ") { "Name $it" }),
        )
        val file = runBlocking(Dispatchers.IO) { checkNotNull(sender.exerciseHandler.export("incline")).file }

        val receipt = import(file)

        val received = data.library().exercises.single { it.id == receipt.rootId }
        assertThat(received.movement).isEqualTo("Chest Press")
        assertThat(received.variations.map { it.name }).containsExactly("Incline")
        assertThat(
            received.options
                .single()
                .name.full,
        ).isEqualTo("Incline Dumbbell Chest Press")
        assertThat(received.options.single().ownPbMinDistanceM).isEqualTo(1_500.0)
        assertThat(received.alternateNames).containsExactly("Name 1", "Name 2", "Name 3", "Name 4", "Name 5")
        assertThat(
            sender
                .exerciseRow("incline")
                ?.alsoKnownAs
                ?.split(", ")
                ?.size,
        ).isEqualTo(7)
        sender.close()
    }

    @Test
    fun aDefaultExerciseIsUsedAndNotAddedAgain() {
        val chest = exerciseId("chest_press")
        val file = runBlocking(Dispatchers.IO) { checkNotNull(data.exerciseHandler.export(chest)).file }
        val before = everything()

        val plan = plan(file)
        val receipt = (write(plan) as ImportResult.Saved).receipt

        assertThat(plan.adds).isEmpty()
        assertThat(plan.root.name).isEqualTo(
            data
                .library()
                .exercises
                .single { it.id == chest }
                .name.full,
        )
        assertThat(receipt.rootId).isEqualTo(chest)
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun aDeletedDefaultStaysDeletedAndComesInAsAnExerciseOfTheUsersOwn() {
        val crunch = exerciseId("crunch")
        val file = runBlocking(Dispatchers.IO) { checkNotNull(data.exerciseHandler.export(crunch)).file }
        data.deleteExercise(crunch)
        val tombstone = data.exerciseRow(crunch)

        val receipt = import(file)

        assertThat(receipt.rootId).isNotEqualTo(crunch)
        assertThat(data.exerciseRow(receipt.rootId)?.movement).isEqualTo("Crunch")
        assertThat(data.exerciseRow(receipt.rootId)?.defaultKey).isNull()
        assertThat(data.exerciseRow(crunch)).isEqualTo(tombstone)
    }

    @Test
    fun aKeyThisVersionDoesNotShipMakesACustomItemWithoutADefaultIdentity() {
        val receipt =
            import(
                sharedExercise(
                    defaultKey = "exercise.zercher_squat",
                    muscles = listOf(serratus(defaultKey = "muscle.serratus")),
                ),
            )

        assertThat(receipt.rootId).isNotEqualTo(exerciseId("zercher_squat"))
        assertThat(data.exerciseRow(receipt.rootId)?.defaultKey).isNull()
        assertThat(groups("Serratus").single().id).isNotEqualTo(defaultId("serratus"))
        assertThat(data.row(defaultId("serratus"))).isNull()
        assertThat(data.exerciseRow(exerciseId("zercher_squat"))).isNull()
    }

    @Test
    fun aDeletedDefaultGroupIsMatchedByNameOrAddedButNeverRestored() {
        data.delete("Triceps")
        val tombstone = data.row(defaultId("triceps"))

        val receipt = import(sharedExercise())

        val added = groups("Triceps").single()
        assertThat(added.id).isNotEqualTo(defaultId("triceps"))
        assertThat(data.exerciseRow(receipt.rootId)?.primaryMuscleId).isEqualTo(added.id)
        assertThat(data.row(defaultId("triceps"))).isEqualTo(tombstone)
    }

    @Test
    fun aGroupIsMatchedByNameWhateverItsCaseAndSpaces() {
        data.repository.saveName("mine", "Serratus", 72)
        data.awaitWrites()
        val mine = data.row("mine")

        val receipt = import(sharedExercise(muscles = listOf(serratus("serratus ", 172_800))))

        assertThat(data.exerciseRow(receipt.rootId)?.primaryMuscleId).isEqualTo("mine")
        assertThat(data.stored().count { it.name.trim().equals("serratus", ignoreCase = true) }).isEqualTo(1)
        // The user's own recovery period stays.
        assertThat(data.row("mine")).isEqualTo(mine)
    }

    @Test
    fun aVariationAndEquipmentAreMatchedByName() {
        data.variationRepository.saveName("deficit", "Deficit")
        data.awaitWrites()

        val receipt =
            import(
                sharedExercise(
                    equipment = listOf(barbell("BARBELL", defaultKey = null)),
                    variations = listOf(VariationV1("v1", null, "deficit")),
                ),
            )

        assertThat(data.exerciseRow(receipt.rootId)?.variation1Id).isEqualTo("deficit")
        assertThat(data.storedOptions().single { it.exerciseId == receipt.rootId }.equipmentId)
            .isEqualTo(equipmentId("barbell"))
        assertThat(data.storedVariations().count { it.name.equals("deficit", ignoreCase = true) }).isEqualTo(1)
    }

    @Test
    fun anArchivedItemIsMatchedAndTheOldestOfSeveralWins() {
        runBlocking(Dispatchers.IO) {
            data.database.muscleGroupDao().insert(
                listOf(
                    newGroup("newer", "Serratus", 24, Instant.parse("2026-02-01T00:00:00Z")),
                    newGroup("b-old", "Serratus", 24, Instant.parse("2026-01-01T00:00:00Z")),
                    newGroup("a-old", "serratus", 24, Instant.parse("2026-01-01T00:00:00Z")).copy(archived = true),
                ),
            )
        }

        val receipt = import(sharedExercise(muscles = listOf(serratus())))

        assertThat(data.exerciseRow(receipt.rootId)?.primaryMuscleId).isEqualTo("a-old")
        assertThat(data.row("a-old")?.archived).isEqualTo(true)
    }

    @Test
    fun anArchivedDefaultIsUsedAndStaysArchived() {
        val smith = equipmentId("smith_machine")
        data.update(checkNotNull(data.equipmentRow(smith)).copy(archived = true))
        val before = data.equipmentRow(smith)

        val receipt =
            import(
                sharedExercise(equipment = listOf(barbell("Smith", defaultKey = "equipment.smith_machine"))),
            )

        assertThat(data.storedOptions().single { it.exerciseId == receipt.rootId }.equipmentId).isEqualTo(smith)
        assertThat(data.equipmentRow(smith)).isEqualTo(before)
    }

    @Test
    fun itemsThatStandForTheSameOneOfTheUsersAreUsedOnce() {
        val receipt =
            import(
                sharedExercise(
                    muscles = listOf(triceps(), serratus("triceps")),
                    equipment =
                        listOf(barbell(), EquipmentV1("q2", null, "barbell", "total_incl_bar", null, true)),
                ),
            )

        assertThat(data.exerciseRow(receipt.rootId)?.secondaryMuscleId).isNull()
        assertThat(data.storedOptions().count { it.exerciseId == receipt.rootId }).isEqualTo(1)
    }

    @Test
    fun aFailureWhileSavingLeavesNothingOfTheImport() {
        var groupWasWritten = false
        val importing =
            importing(
                mapOf(
                    "fake" to
                        AfterMuscleGroups {
                            groupWasWritten =
                                data.database
                                    .muscleGroupDao()
                                    .findLive()
                                    .any { it.name == "Serratus" }
                            error("Storage is full")
                        },
                ),
            )
        val before = everything()

        val result = write(plan(sharedExercise(), importing), importing)

        assertThat(groupWasWritten).isTrue()
        assertThat(result).isEqualTo(ImportResult.Refused(PortableError.SaveFailed))
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun handlersRunInTheirOrderAndAreCounted() {
        val fake = AfterMuscleGroups {}
        val importing = importing(mapOf("fake" to fake))

        val plan = plan(sharedExercise(), importing)

        assertThat(fake.planned).containsExactlyInAnyOrder("m1", "m2")
        assertThat(plan.adds).contains(ItemCount(7, 2))
        assertThat(plan.sections.keys.toList())
            .containsExactly(
                "muscle_group",
                "fake",
                "equipment",
                "variation",
                "exercise",
                "gym",
                "exercise_block",
                "session",
                "routine",
                "program",
            )
    }

    @Test
    fun aReusedItemThatWentAwaySinceThePreviewSavesNothing() {
        val plan = plan(sharedExercise())
        data.delete("Triceps")
        val before = everything()

        val result = write(plan)

        assertThat(result).isEqualTo(ImportResult.Refused(PortableError.ContentChanged))
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun aProcessKilledWhileSavingLeavesAllOrNothing() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val live = File(folder.newFolder("live"), "denz.db")
        val killed = folder.newFolder("killed")
        val saved = folder.newFolder("saved")

        fun open(file: File) = Room.databaseBuilder(context, DenzDatabase::class.java, file.path).build()

        fun copyTo(directory: File) =
            listOf(live.name, "${live.name}-wal").forEach {
                File(live.parentFile, it).copyTo(File(directory, it), overwrite = true)
            }

        fun stored(directory: File): Pair<Int, Int> {
            val database = open(File(directory, live.name))
            return runBlocking(Dispatchers.IO) {
                database.muscleGroupDao().findLive().size to database.exerciseDao().findLive().size
            }.also { database.close() }
        }

        val database = open(live)
        val importing =
            Importing(
                database,
                data.queue,
                data.clock,
                ExerciseRepository(context, database, data.queue, data.clock, emptySet()),
                data.importer(),
                data.ids,
                // What the files hold in the middle of the transaction is what a kill there leaves behind.
                mapOf("fake" to AfterMuscleGroups { copyTo(killed) }),
            )

        val result = write(plan(sharedExercise(), importing), importing)
        assertThat(result).isInstanceOf<ImportResult.Saved>()
        copyTo(saved)
        database.close()

        assertThat(stored(killed)).isEqualTo(0 to 0)
        assertThat(stored(saved)).isEqualTo(2 to 1)
    }

    @Test
    fun whatOnlyAReusedItemNeedsIsNeitherCountedNorSaved() {
        val chest = exerciseId("chest_press")
        val before = everything()

        val plan =
            plan(
                sharedExercise(
                    movement = "Chest Press",
                    defaultKey = "exercise.chest_press",
                    muscles = listOf(serratus()),
                    equipment = listOf(barbell("Trap bar", defaultKey = null)),
                    variations = listOf(VariationV1("v1", null, "Deficit")),
                ),
            )
        val receipt = (write(plan) as ImportResult.Saved).receipt

        assertThat(plan.adds).isEmpty()
        assertThat(plan.uses).isEqualTo(counts("exercise" to 1))
        assertThat(receipt.rootId).isEqualTo(chest)
        // The user's Chest Press keeps its own muscles, equipment and variations.
        assertThat(everything()).isEqualTo(before)
    }

    @Test
    fun aFailedDefaultContentImportLetsTheImportGoAheadWithoutADefaultIdentity() {
        val chest = exerciseId("chest_press")
        val file = runBlocking(Dispatchers.IO) { checkNotNull(data.exerciseHandler.export(chest)).file }
        val fresh = MasterDataFixture()
        val importer = fresh.importer()
        val importing =
            Importing(fresh.database, fresh.queue, fresh.clock, fresh.exerciseRepository, importer, fresh.ids)
        val database = fresh.database.openHelper.writableDatabase
        database.execSQL("CREATE TRIGGER refuse BEFORE INSERT ON muscle_group BEGIN SELECT RAISE(ABORT, 'no'); END")
        val content = accepted(file)

        val plan =
            runBlocking(Dispatchers.IO) {
                val planning = async { importing.planner.plan(content) }
                delay(200)
                assertThat(planning.isCompleted).isFalse()
                importer.start()
                planning.await()
            }
        assertThat(runBlocking { importer.firstImportDone.first() }).isFalse()
        database.execSQL("DROP TRIGGER refuse")
        val receipt = (write(plan, importing) as ImportResult.Saved).receipt

        val added = checkNotNull(fresh.exerciseRow(receipt.rootId))
        assertThat(added.id).isNotEqualTo(chest)
        assertThat(added.movement).isEqualTo("Chest Press")
        assertThat(added.defaultKey).isNull()
        assertThat(fresh.exerciseRow(chest)).isNull()
        assertThat(fresh.stored().mapNotNull { it.defaultKey }).isEmpty()
        assertThat(fresh.stored().isNotEmpty()).isTrue()
        assertThat(fresh.storedEquipment().isNotEmpty()).isTrue()

        // As a later start does.
        fresh.seed()

        assertThat(fresh.exerciseRow(chest)?.defaultKey).isEqualTo("exercise.chest_press")
        assertThat(fresh.exerciseRow(receipt.rootId)).isEqualTo(added)
        fresh.close()
    }

    @Test
    fun aFailedUndoKeepsEveryImportedItem() {
        val receipt = import(sharedExercise())
        val imported = everything()
        data.database.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER refuse BEFORE UPDATE ON exercise BEGIN SELECT RAISE(ABORT, 'refused'); END",
        )

        val undone = runBlocking(Dispatchers.IO) { data.importing.writer.undo(receipt) }

        assertThat(undone).isFalse()
        assertThat(everything()).isEqualTo(imported)
        assertThat(data.exerciseRow(receipt.rootId)?.deletedAt).isNull()
        assertThat(groups("Serratus").single().deletedAt).isNull()
    }

    @Test
    fun undoRemovesWhatTheImportAddedAndNothingElse() {
        val before = everything()
        val receipt = import(sharedExercise())
        val group = groups("Serratus").single().id
        val option = data.storedOptions().single { it.exerciseId == receipt.rootId }.id

        val undone = runBlocking(Dispatchers.IO) { data.importing.writer.undo(receipt) }

        assertThat(undone).isTrue()
        assertThat(everything()).isEqualTo(before)
        assertThat(data.exerciseRow(receipt.rootId)?.deletedAt).isNotNull()
        assertThat(data.row(group)?.deletedAt).isNotNull()
        assertThat(data.optionRow(option)?.deletedAt).isNotNull()
    }

    @Test
    fun anItemThatNothingUsesIsNeitherCountedNorSaved() {
        // Without its default key the exercise is new here, so that what it refers to is needed.
        val content =
            accepted(
                portableResource("hostile/unused-item.denz.json")
                    .decodeToString()
                    .replace(""""defaultKey": "exercise.incline_chest_press",""", "")
                    .encodeToByteArray(),
            )
        val neck = data.row(defaultId("neck"))

        val plan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(content) }
        val receipt = (write(plan) as ImportResult.Saved).receipt

        val muscleGroups =
            data.importing.handlers
                .getValue("muscle_group")
                .countLabel
        assertThat(
            plan.adds
                .filterIsInstance<ItemCount>()
                .single { it.label == muscleGroups }
                .count,
        ).isEqualTo(1)
        assertThat(plan.uses.single { it.label == muscleGroups }.count).isEqualTo(1)
        assertThat(receipt.created.getValue("muscle_group").size).isEqualTo(1)
        assertThat(data.row(defaultId("neck"))).isEqualTo(neck)
    }

    @Test
    fun aNameThatLooksLikeAPathIsOnlyText() {
        val files = ApplicationProvider.getApplicationContext<Context>().dataDir

        val receipt = import(sharedExercise(movement = "../../databases/escape.db"))

        assertThat(data.exerciseRow(receipt.rootId)?.movement).isEqualTo("../../databases/escape.db")
        assertThat(files.walk().none { it.name == "escape.db" }).isTrue()
    }

    @Test
    fun aCreditOnAnExerciseIsNeitherPlannedNorStored() {
        val content = accepted(portableResource("hostile/credit.denz.json"))

        assertThat(content.file.credit).isNull()
        val plan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(content) }
        assertThat(write(plan)).isEqualTo(
            ImportResult.Saved(
                ImportReceipt(plan.root.id, plan.root.name, plan.sections.mapValues { it.value.created }),
            ),
        )
    }

    @Test
    fun anOlderFileImportsTheValuesItDescribed() {
        val read =
            runBlocking { readPortableFile(OlderFile.bytes, setOf(UnitType.EXERCISE), readers = OlderFile.readers) }
        val content = (read as ReadResult.Accepted).content

        val plan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(content) }
        val receipt = (write(plan) as ImportResult.Saved).receipt

        assertThat(plan.root.name).isEqualTo("Punch")
        assertThat(data.exerciseRow(receipt.rootId)?.movement).isEqualTo("Punch")
        assertThat(data.exerciseRow(receipt.rootId)?.trackingType).isEqualTo("reps")
        assertThat(groups("Serratus").single().recoverySeconds).isEqualTo(86_400.0)
    }

    @Test
    fun thePreviewWaitsForTheDefaultContentAndThenUsesIt() {
        val fresh = MasterDataFixture()
        val content = accepted(sharedExercise())

        val plan =
            runBlocking(Dispatchers.IO) {
                val planning = async { fresh.importing.planner.plan(content) }
                delay(200)
                assertThat(planning.isCompleted).isFalse()
                fresh.seed()
                planning.await()
            }

        assertThat(plan.uses.map { it.count }).containsExactly(1, 1)
        assertThat(plan.sections.getValue("equipment").reused).isEqualTo(setOf(equipmentId("barbell")))
        fresh.close()
    }
}
