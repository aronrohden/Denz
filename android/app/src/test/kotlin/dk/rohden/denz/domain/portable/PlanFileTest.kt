package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.runBlocking
import org.junit.Test

/** The strict checks of the plan units, on hostile changes to the committed files of version 3. */
class PlanFileTest {
    private val program = read("v3/program.denz.json")
    private val routine = program.routines.single()
    private val session = program.sessions.single()
    private val plank = program.exerciseBlocks.single { it.ref == "b2" }

    private fun read(name: String) = formatReaders.getValue(SCHEMA_VERSION)(portableResource(name))

    private fun result(
        bytes: ByteArray,
        readers: Map<Int, (ByteArray) -> PortableFileV3> = formatReaders,
    ) = runBlocking { readPortableFile(bytes, UnitType.entries.toSet(), readers = readers) }

    private fun errorOf(file: PortableFileV3) = (result(PortableJson.encode(file)) as? ReadResult.Refused)?.error

    private fun invalid(category: InvalidCategory) = PortableError.Invalid(category)

    private fun errorWithRoutine(change: (RoutineV3) -> RoutineV3) =
        errorOf(program.copy(routines = listOf(change(routine))))

    private fun errorWithSession(change: (SessionV3) -> SessionV3) =
        errorOf(program.copy(sessions = listOf(change(session))))

    private fun errorWithBlock(change: (ExerciseBlockV1) -> ExerciseBlockV1) =
        errorOf(program.copy(exerciseBlocks = program.exerciseBlocks.map { if (it.ref == "b2") change(it) else it }))

    private fun phases(count: Int): PortableFileV3 {
        val routines =
            List(count) {
                RoutineV3("r${it + 1}", length = "once", gapDays = 0, days = listOf(RoutineDayV3(rest = true)))
            }
        return program.copy(
            programs = listOf(program.programs.single().copy(phases = routines.map { it.ref })),
            routines = routines,
            sessions = emptyList(),
            exerciseBlocks = emptyList(),
        )
    }

    @Test
    fun theCommittedFilesOfEveryUnitAreAcceptedAndKeepTheirBytes() {
        for (name in listOf("program", "routine", "session", "exercise-block")) {
            val bytes = portableResource("v3/$name.denz.json")
            val result = result(bytes)

            assertThat(result, name = name).isInstanceOf<ReadResult.Accepted>()
            assertThat(
                PortableJson.encode((result as ReadResult.Accepted).content.file).decodeToString(),
                name = name,
            ).isEqualTo(bytes.decodeToString())
        }
    }

    // "Older app opens a new program file": such an app has the readers of versions 1 and 2 only.
    @Test
    fun aProgramFileIsANewerVersionToAReaderOfTheEarlierVersions() {
        val earlier = formatReaders.filterKeys { it < SCHEMA_VERSION }

        for (name in listOf("program", "routine", "session", "exercise-block")) {
            assertThat(result(portableResource("v3/$name.denz.json"), earlier), name = name)
                .isEqualTo(ReadResult.Refused(PortableError.NewerVersion))
        }
    }

    @Test
    fun filesOfTheEarlierVersionsAreReadAsBefore() {
        for (name in listOf(
            "v1/exercise.denz.json",
            "v1/exercise-block.denz.json",
            "v2/sled-push.denz.json",
            "v2/gym-configured.denz.json",
        )) {
            assertThat(result(portableResource(name)), name = name).isInstanceOf<ReadResult.Accepted>()
        }
    }

    @Test
    fun aSessionUsedTwiceMakesTheFileInvalid() {
        val twice = errorWithRoutine { it.copy(days = listOf(it.days.first(), it.days.first())) }

        assertThat(twice).isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorWithSession { it.copy(blocks = it.blocks + "b1") })
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorOf(program.copy(programs = program.programs.map { it.copy(phases = listOf("r1", "r1")) })))
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun anItemWithoutAParentOrOfTheWrongKindMakesTheFileInvalid() {
        assertThat(errorWithSession { it.copy(blocks = listOf("b1", "b2")) })
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorWithSession { it.copy(blocks = it.blocks + "b9") })
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorWithSession { it.copy(blocks = listOf("x1")) }).isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorWithRoutine { it.copy(days = listOf(RoutineDayV3(false, listOf("b1")))) })
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
        assertThat(errorOf(program.copy(root = RootV1("session", "r1"))))
            .isEqualTo(invalid(InvalidCategory.REFERENCE))
    }

    @Test
    fun morePartsThanTheLimitsMakeTheFileHoldTooMuch() {
        assertThat(errorOf(phases(20))).isEqualTo(null)
        assertThat(errorOf(phases(21))).isEqualTo(PortableError.TooLarge)
        assertThat(errorWithRoutine { it.copy(days = it.days + List(59) { RoutineDayV3(rest = true) }) })
            .isEqualTo(PortableError.TooLarge)
        assertThat(errorWithRoutine { it.copy(days = listOf(RoutineDayV3(false, List(6) { "s1" }))) })
            .isEqualTo(PortableError.TooLarge)
        assertThat(errorWithSession { it.copy(blocks = List(41) { "b1" }) })
            .isEqualTo(PortableError.TooLarge)
    }

    @Test
    fun setsThatDoNotFitTheTrackingTypeMakeTheFileInvalid() {
        val lifted = listOf(SetV1(SetKind.WORKING.code, reps = 8, weightKg = 60.0))

        assertThat(errorWithBlock { it.copy(sets = lifted) }).isEqualTo(invalid(InvalidCategory.CODE))
        assertThat(errorWithBlock { plank }).isEqualTo(null)
    }

    @Test
    fun aPlannedBlockNeedsAWorkingSetAndNotesTheAppTakes() {
        assertThat(errorWithBlock { it.copy(sets = emptyList()) }).isEqualTo(invalid(InvalidCategory.RANGE))
        assertThat(errorWithBlock { it.copy(sets = listOf(SetV1(SetKind.WARMUP.code))) })
            .isEqualTo(invalid(InvalidCategory.RANGE))
        assertThat(errorWithBlock { it.copy(notes = "a".repeat(1_001)) }).isEqualTo(invalid(InvalidCategory.TEXT))
    }

    @Test
    fun theLengthAndTheBreakOfAPhaseFollowTheirRules() {
        for (change in listOf<(RoutineV3) -> RoutineV3>(
            { it.copy(length = "repeat", repeatCount = null) },
            { it.copy(length = "repeat", repeatCount = 1) },
            { it.copy(length = "repeat", repeatCount = 100) },
            { it.copy(length = "once", repeatCount = 2) },
            { it.copy(gapDays = -1) },
            { it.copy(gapDays = 91) },
            { it.copy(length = "forever", repeatCount = null, gapDays = 1) },
            { it.copy(days = emptyList()) },
            { it.copy(days = listOf(RoutineDayV3(rest = false))) },
            { it.copy(days = listOf(RoutineDayV3(rest = true, sessions = listOf("s1")))) },
        )) {
            assertThat(errorWithRoutine(change), name = "${change(routine)}").isEqualTo(invalid(InvalidCategory.RANGE))
        }
        assertThat(errorWithRoutine { it.copy(length = "twice", repeatCount = null) })
            .isEqualTo(invalid(InvalidCategory.CODE))
        assertThat(errorWithRoutine { it.copy(length = "forever", repeatCount = null, gapDays = 0) }).isEqualTo(null)
    }

    @Test
    fun onlyTheLastPhaseMayRepeatForever() {
        val forever = routine.copy(length = "forever", repeatCount = null, gapDays = 0)
        val last = RoutineV3("r2", length = "once", gapDays = 0, days = listOf(RoutineDayV3(rest = true)))
        val file =
            program.copy(
                programs = listOf(program.programs.single().copy(phases = listOf("r1", "r2"))),
                routines = listOf(forever, last),
            )

        assertThat(errorOf(file)).isEqualTo(invalid(InvalidCategory.RANGE))
    }

    @Test
    fun namesAndTimesFollowTheRulesOfTheApp() {
        val named = program.programs.single()

        for (name in listOf(" ", "a".repeat(61), "a\u202Eb")) {
            assertThat(errorOf(program.copy(programs = listOf(named.copy(name = name)))), name = name)
                .isEqualTo(invalid(InvalidCategory.TEXT))
        }
        assertThat(errorWithRoutine { it.copy(name = "a".repeat(41)) }).isEqualTo(invalid(InvalidCategory.TEXT))
        assertThat(errorWithSession { it.copy(name = "a\nb") }).isEqualTo(invalid(InvalidCategory.TEXT))
        assertThat(errorWithSession { it.copy(timeOfDayMinutes = 1_440) }).isEqualTo(invalid(InvalidCategory.RANGE))
    }
}
