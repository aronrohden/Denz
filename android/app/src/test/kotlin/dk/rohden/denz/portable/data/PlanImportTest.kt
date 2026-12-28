package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotEmpty
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.program.rows
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.portable.ExerciseBlockV1
import dk.rohden.denz.domain.portable.InvalidCategory
import dk.rohden.denz.domain.portable.PortableError
import dk.rohden.denz.domain.portable.PortableFileV3
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.domain.portable.ProgramV3
import dk.rohden.denz.domain.portable.ReadResult
import dk.rohden.denz.domain.portable.RoutineDayV3
import dk.rohden.denz.domain.portable.RoutineV3
import dk.rohden.denz.domain.portable.SessionV3
import dk.rohden.denz.domain.portable.UnitType
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.domain.portable.readPortableFile
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.insertSplit
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The import of the plan units through the pipeline of the portable format, over real storage. */
@RunWith(RobolectricTestRunner::class)
class PlanImportTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    private fun file(name: String) = formatReaders.getValue(3)(portableResource("v3/$name.denz.json"))

    private fun plan(
        file: PortableFileV3,
        target: ImportTarget? = null,
    ): ImportPlan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(file), target) }

    private fun write(plan: ImportPlan): ImportResult =
        runBlocking(Dispatchers.IO) { data.importing.writer.write(plan) }

    private fun import(
        file: PortableFileV3,
        target: ImportTarget? = null,
    ): ImportReceipt = (write(plan(file, target)) as ImportResult.Saved).receipt

    private fun undo(receipt: ImportReceipt) = runBlocking(Dispatchers.IO) { data.importing.writer.undo(receipt) }

    private fun program(id: String): Program? =
        runBlocking(Dispatchers.IO) { data.programRepository.observeTree(id).first() }

    private fun split() = checkNotNull(program("split"))

    private fun push() =
        split()
            .phases
            .single()
            .days
            .first()
            .sessions
            .single()

    private fun library() =
        listOf(data.storedExercises(), data.storedOptions(), data.storedEquipment(), data.stored()).map { it.toSet() }

    private fun count(
        label: Int,
        count: Int,
    ) = ItemCount(label, count)

    // 3 phases of 8 days with a session each, all holding the default Chest Press and two exercises of the file's own.
    private fun hypertrophy(): PortableFileV3 {
        val shared = file("program")
        val chest = shared.exerciseBlocks[0]
        val squeeze = shared.exerciseBlocks[2]
        val fly = shared.exercises[2].copy(ref = "x4", movement = "Cable Fly")
        val sessions = List(24) { SessionV3("s$it", "Day ${it + 1}", blocks = listOf("a$it", "b$it", "c$it")) }
        return shared.copy(
            credit = shared.credit?.copy(authorName = "Alice"),
            exercises = listOf(shared.exercises[0], shared.exercises[2], fly),
            exerciseBlocks =
                List(24) { chest.copy(ref = "a$it") } +
                    List(24) { squeeze.copy(ref = "b$it") } +
                    List(24) { squeeze.copy(ref = "c$it", exercise = "x4") },
            programs = listOf(ProgramV3("p1", "Hypertrophy", listOf("r0", "r1", "r2"))),
            routines =
                List(3) { phase ->
                    RoutineV3(
                        "r$phase",
                        length = "once",
                        gapDays = 0,
                        days = List(8) { RoutineDayV3(false, listOf("s${phase * 8 + it}")) },
                    )
                },
            sessions = sessions,
        )
    }

    @Test
    fun aProgramFileIsPreviewedWithItsCountsAndCreditAndSavedAsADraftThatReusesTheDefaultExercise() {
        val before = library()

        val plan = plan(hypertrophy())

        assertThat(plan.root.name).isEqualTo("Hypertrophy")
        assertThat(plan.root.typeLabel).isEqualTo(R.string.import_type_program)
        assertThat(
            plan.content.file.credit
                ?.authorName,
        ).isEqualTo("Alice")
        assertThat(plan.adds).containsAtLeast(
            count(R.plurals.import_count_exercise, 2),
            count(R.plurals.import_count_phase, 3),
            count(R.plurals.import_count_session, 24),
        )
        assertThat(data.storedPrograms()).isEmpty()
        assertThat(library()).isEqualTo(before)

        val receipt = (write(plan) as ImportResult.Saved).receipt

        val program = checkNotNull(program(receipt.rootId))
        assertThat(program.name).isEqualTo("Hypertrophy")
        assertThat(program.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
        assertThat(program.creditName).isEqualTo("Alice")
        assertThat(program.phases.map { it.days.size }).containsExactly(8, 8, 8)
        val blocks =
            program.phases.flatMap { phase ->
                phase.days.flatMap { day -> day.sessions.flatMap { it.blocks } }
            }
        assertThat(blocks.filter { it.exerciseId == exerciseId("chest_press") }.size).isEqualTo(24)
        val chest = blocks.first()
        assertThat(chest.optionId).isEqualTo(optionId("chest_press", "dumbbell", "per_hand"))
        assertThat(chest.notes).isEqualTo("Slowly")
        assertThat(chest.sets.map { it.reps }).containsExactly(12, 8, 8)
        assertThat(chest.sets.first().kind).isEqualTo(SetKind.Known.WARMUP)
        assertThat(chest.sets[1].cooldownSeconds).isEqualTo(120.0)
        // The two working sets differ in their rest.
        assertThat(chest.customised).isTrue()
        assertThat(blocks[1].customised).isFalse()
        // Nothing the user had is changed.
        library().zip(before).forEach { (now, earlier) -> assertThat(now.containsAll(earlier)).isTrue() }
    }

    @Test
    fun anUndoneProgramImportRemovesTheProgramAndTheExercisesItCreated() {
        val before = library()
        val receipt = import(hypertrophy())

        assertThat(undo(receipt)).isTrue()

        assertThat(data.storedPrograms()).isEmpty()
        assertThat(checkNotNull(data.programRow(receipt.rootId)).deletedAt).isNotNull()
        assertThat(library()).isEqualTo(before)
    }

    @Test
    fun aPhaseSessionAndBlockFileEachBecomeANewDraftProgramThatHoldsThem() {
        for ((unit, name) in listOf("routine" to "Base", "session" to "Push", "exercise-block" to "Imported program")) {
            val receipt = import(file(unit))

            val program = checkNotNull(program(receipt.rootId))
            assertThat(program.name, name = unit).isEqualTo(name)
            assertThat(program.lifecycle).isEqualTo(Lifecycle.Known.DRAFT)
            assertThat(program.creditName).isNull()
            val phase = program.phases.single()
            if (unit == "routine") {
                assertThat(phase.days.map { it.rest }).containsExactly(false, true)
                assertThat(phase.length).isEqualTo(PhaseLength.Repeat(4))
            } else {
                val session =
                    phase.days
                        .single()
                        .sessions
                        .single()
                assertThat(session.name).isEqualTo("Push".takeIf { unit == "session" })
                assertThat(session.blocks.size).isEqualTo(if (unit == "session") 3 else 1)
            }
        }
    }

    @Test
    fun anExerciseBlockFileOfAnEarlierVersionBecomesANewDraftProgramHoldingTheBlock() {
        val receipt =
            (
                write(
                    runBlocking(Dispatchers.IO) {
                        data.importing.planner.plan(accepted(portableResource("v1/exercise-block.denz.json")))
                    },
                ) as ImportResult.Saved
            ).receipt

        val program = checkNotNull(program(receipt.rootId))
        val block =
            program.phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
                .single()
        assertThat(program.name).isEqualTo("Imported program")
        assertThat(block.sets.map { it.kind })
            .containsAtLeast(SetKind.Known.WARMUP, SetKind.Known.WORKING)
    }

    @Test
    fun aBlockIsAddedAtTheEndOfTheChosenSessionAndUndoTakesItOutAgain() {
        data.insertSplit()
        val before = push().blocks.map { it.id }

        val receipt = import(file("exercise-block"), ImportTarget(TargetKind.SESSION, "push"))

        assertThat(receipt.rootId).isEqualTo("split")
        assertThat(push().blocks.map { it.id }.dropLast(1)).isEqualTo(before)
        assertThat(push().blocks.last().exerciseId).isEqualTo(exerciseId("chest_press"))

        assertThat(undo(receipt)).isTrue()

        assertThat(push().blocks.map { it.id }).isEqualTo(before)
        assertThat(data.storedPrograms().map { it.id }).containsExactly("split")
    }

    @Test
    fun aSessionIsAddedToTheChosenDayAndAPhaseToTheChosenProgram() {
        data.insertSplit()

        import(file("session"), ImportTarget(TargetKind.DAY, "monday"))
        val phase = import(file("routine"), ImportTarget(TargetKind.PROGRAM, "split"))

        val program = split()
        assertThat(
            program.phases
                .first()
                .days
                .first()
                .sessions
                .map { it.name },
        ).containsExactly("Push", "Push")
        assertThat(program.phases.map { it.name }).containsExactly("Base", "Base")

        assertThat(undo(phase)).isTrue()

        assertThat(split().phases.map { it.id }).containsExactly("base")
    }

    @Test
    fun aPhaseThatRepeatedForeverDoesSoAgainAfterAnAddedPhaseIsUndone() {
        data.insertSplit()
        data.insertPhases(phaseRow("peak", "split", 1, "Peak").copy(lengthKind = "forever"))

        val receipt = import(file("routine"), ImportTarget(TargetKind.PROGRAM, "split"))

        assertThat(split().phases[1].length).isEqualTo(PhaseLength.Once)

        assertThat(undo(receipt)).isTrue()

        assertThat(split().phases.map { it.id }).containsExactly("base", "peak")
        assertThat(split().phases.last().length).isEqualTo(PhaseLength.Forever)
    }

    @Test
    fun aTargetDeletedSinceThePreviewSavesNothing() {
        data.insertSplit()
        val plan = plan(file("exercise-block"), ImportTarget(TargetKind.SESSION, "push"))
        val before = library()
        runBlocking(Dispatchers.IO) {
            data.planWriter.delete("split").await()
        }

        val result = write(plan)

        assertThat(result).isEqualTo(ImportResult.Refused(PortableError.ContentChanged))
        assertThat(data.storedPrograms()).isEmpty()
        assertThat(library()).isEqualTo(before)
    }

    @Test
    fun aSetKeepsOnlyTheValuesThatTheUsersExerciseTracks() {
        data.insertSplit()
        val chest = checkNotNull(data.exerciseRow(exerciseId("chest_press")))
        data.update(chest.copy(trackingType = "duration"))

        val receipt = import(file("exercise-block"))

        val sets =
            checkNotNull(program(receipt.rootId))
                .phases
                .single()
                .days
                .single()
                .sessions
                .single()
                .blocks
                .single()
                .sets
        assertThat(sets.mapNotNull { it.reps }).isEmpty()
        assertThat(sets.mapNotNull { it.weightKg }).isEmpty()
    }

    @Test
    fun theBlocksOfAFileMustFitTheTrackingTypeOfTheirExercise() {
        val shared = file("session")
        val lifted = shared.exerciseBlocks[0].sets
        val blocks: List<ExerciseBlockV1> =
            shared.exerciseBlocks.map { if (it.ref == "b2") it.copy(sets = lifted) else it }

        val result =
            runBlocking {
                readPortableFile(
                    PortableJson.encode(shared.copy(exerciseBlocks = blocks)),
                    UnitType.entries.toSet(),
                )
            }

        assertThat(result).isEqualTo(
            ReadResult.Refused(
                PortableError.Invalid(InvalidCategory.CODE),
            ),
        )
    }

    @Test
    fun aDefaultKeyInAFileIsNotTakenOverByAnyRow() {
        val shared = file("program")

        val receipt = import(shared.copy(programs = shared.programs.map { it.copy(defaultKey = "program.demo") }))

        assertThat(receipt.rootId).isNotEqualTo(DefaultIds.of("program", "program.demo"))
        assertThat(checkNotNull(data.programRow(receipt.rootId)).defaultKey).isNull()
        val rows = runBlocking { data.database.planDao().rows(receipt.rootId) }
        val keys =
            listOf(
                rows.phases.map { it.defaultKey },
                rows.days.map { it.defaultKey },
                rows.sessions.map { it.defaultKey },
                rows.blocks.map { it.defaultKey },
                rows.sets.map { it.defaultKey },
            )
        keys.forEach {
            assertThat(it).isNotEmpty()
            assertThat(it.filterNotNull()).isEmpty()
        }
    }

    @Test
    fun nothingIsAddedToADefaultProgramOrItsDaysAndSessions() {
        data.insertSplit()
        data.update(checkNotNull(data.programRow("split")).copy(defaultKey = "program.demo"))

        fun stored() = data.programRow("split") to runBlocking { data.database.planDao().rows("split") }.ids

        val before = stored()
        val library = library()

        listOf(
            "routine" to ImportTarget(TargetKind.PROGRAM, "split"),
            "session" to ImportTarget(TargetKind.DAY, "monday"),
            "exercise-block" to ImportTarget(TargetKind.SESSION, "push"),
        ).forEach { (unit, target) ->
            assertThat(write(plan(file(unit), target)), name = unit)
                .isEqualTo(ImportResult.Refused(PortableError.ContentChanged))
        }

        assertThat(stored()).isEqualTo(before)
        assertThat(library()).isEqualTo(library)
    }
}
