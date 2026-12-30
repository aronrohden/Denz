package dk.rohden.denz.data.program

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanCopier
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.program.block
import dk.rohden.denz.domain.program.exerciseName
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.insertLargeProgram
import dk.rohden.denz.testing.insertPlanned
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime

private const val PROGRAM = "program"
private const val PHASE = "program_phase"
private const val DAY = "program_day"
private const val SESSION = "program_session"
private const val BLOCK = "program_block"
private const val SET = "program_set"
private const val RUN = "program_run"

/**
 * Edits of a plan that has been trained. The table `logged_set` stands for the copy that workout logging takes of the
 * targets, and every write to every table is noted.
 */
@RunWith(RobolectricTestRunner::class)
class PlanHistoryTest {
    private val data = MasterDataFixture()
    private val writer = data.planWriter
    private val sql by lazy { data.database.openHelper.writableDatabase }

    @After
    fun close() = data.close()

    private fun tree(programId: String = "strength"): Program =
        checkNotNull(runBlocking { data.programRepository.observeTree(programId).first() })

    private fun write(edit: PlanEdit) = assertThat(runBlocking { writer.write("strength", edit).await() }).isTrue()

    private fun logWorkout(sessionId: String) {
        sql.execSQL("CREATE TABLE logged_set (exercise_id TEXT, reps INTEGER, weight_kg REAL)")
        tree().session(sessionId)!!.blocks.forEach { block ->
            block.sets.forEach {
                sql.execSQL(
                    "INSERT INTO logged_set VALUES (?, ?, ?)",
                    arrayOf<Any?>(block.exerciseId, it.reps, it.weightKg),
                )
            }
        }
    }

    private fun logged(): List<String> =
        sql.query("SELECT * FROM logged_set WHERE exercise_id = 'press-exercise'").use { rows ->
            generateSequence { if (rows.moveToNext()) "${rows.getInt(1)} @ ${rows.getDouble(2)}" else null }.toList()
        }

    private fun planned(): List<String> = tree().block("press")!!.sets.map { "${it.reps} @ ${it.weightKg}" }

    private fun noteWrites() {
        sql.execSQL("CREATE TABLE write_log (name TEXT NOT NULL, row INTEGER NOT NULL)")
        val tables =
            sql
                .query(
                    "SELECT name FROM sqlite_master WHERE type = 'table' AND name != 'write_log'",
                ).use { rows -> generateSequence { if (rows.moveToNext()) rows.getString(0) else null }.toList() }
                .filterNot { it.startsWith("sqlite_") }
        tables.forEach { table ->
            listOf("INSERT" to "NEW", "UPDATE" to "NEW", "DELETE" to "OLD").forEach { (operation, row) ->
                sql.execSQL(
                    "CREATE TRIGGER log_${table}_$operation AFTER $operation ON $table " +
                        "BEGIN INSERT INTO write_log VALUES ('$table', $row.rowid); END",
                )
            }
        }
    }

    /** The rows written since the last call, counted by table. */
    private fun written(): Map<String, Int> {
        val counts =
            sql.query("SELECT name, COUNT(DISTINCT row) FROM write_log GROUP BY name").use { rows ->
                generateSequence { if (rows.moveToNext()) rows.getString(0) to rows.getInt(1) else null }.toMap()
            }
        sql.execSQL("DELETE FROM write_log")
        return counts
    }

    private fun changeToFourTimesTenAtFiftyFive() {
        val sets = tree().block("press")!!.sets
        val all = sets + sets.last().copy(id = "added")
        write(PlanEdit.ResizeSets("press", all))
        write(PlanEdit.SetTargets("press", TargetField.REPS, all.associate { it.id to 10.0 }))
        write(PlanEdit.SetTargets("press", TargetField.WEIGHT, all.associate { it.id to 55.0 }))
    }

    @Test
    fun anEditAfterALoggedWorkoutLeavesWhatWasPlannedForIt() {
        data.insertPlanned()
        logWorkout("push")

        changeToFourTimesTenAtFiftyFive()

        assertThat(planned()).isEqualTo(List(4) { "10 @ 55.0" })
        assertThat(logged()).isEqualTo(List(3) { "8 @ 60.0" })
    }

    @Test
    fun aRunningWorkoutKeepsItsTargetsAndNoEditWritesOutsideThePlan() {
        data.insertPlanned()
        logWorkout("push")
        noteWrites()

        changeToFourTimesTenAtFiftyFive()
        write(PlanEdit.DeleteBlock("press"))

        assertThat(logged()).isEqualTo(List(3) { "8 @ 60.0" })
        assertThat(written().keys).isEqualTo(setOf(BLOCK, SET))
    }

    @Test
    fun restartingAndDeletingLeaveLoggedWorkoutsAsTheyWere() {
        data.insertPlanned("completed")
        logWorkout("push")

        runBlocking { writer.restart("strength").await() }
        assertThat(logged()).isEqualTo(List(3) { "8 @ 60.0" })
        runBlocking { writer.delete("strength").await() }

        assertThat(logged()).isEqualTo(List(3) { "8 @ 60.0" })
    }

    @Test
    fun theNextSessionPlansWhatWasAddedToAnActiveProgramToday() =
        runTest {
            data.seed()
            data.addChestExercise("lat", "Lat Pulldown")
            data.insertPlanned()

            data.programRepository.observeTree("strength").test {
                assertThat(awaitItem()!!.session("pull")!!.blocks).isEmpty()
                write(
                    PlanEdit.InsertBlock(
                        "pull",
                        Block("new", "lat", null, "lat-option", null, null, customised = false, sets = emptyList()),
                        0,
                    ),
                )

                val pull = awaitItem()!!.session("pull")!!
                assertThat(
                    pull.blocks
                        .single()
                        .exerciseName!!
                        .full,
                ).isEqualTo("Barbell Lat Pulldown")
                cancelAndIgnoreRemainingEvents()
            }
        }

    @Test
    fun plansAreEditableInEveryLifecycleState() {
        listOf("draft", "active", "completed").forEach { lifecycle ->
            val id = lifecycle
            data.insert(
                dk.rohden.denz.testing
                    .programRow(id, "Plan", lifecycle),
            )

            assertThat(runBlocking { writer.write(id, PlanEdit.SetProgramName("Renamed")).await() }, lifecycle)
                .isTrue()

            assertThat(data.programRow(id)!!.name, lifecycle).isEqualTo("Renamed")
        }
    }

    // Design D7: each edit is one small transaction of the rows it concerns.
    @Test
    fun everyEditWritesOnlyTheRowsItConcerns() {
        data.insertPlanned()
        noteWrites()

        fun check(
            edit: PlanEdit,
            vararg rows: Pair<String, Int>,
        ) {
            write(edit)
            assertThat(written(), edit.toString()).isEqualTo(rows.toMap())
        }

        // Field edits.
        check(PlanEdit.SetProgramName("Renamed"), PROGRAM to 1)
        check(PlanEdit.SetPhaseName("base", "Build"), PHASE to 1)
        check(PlanEdit.SetPhaseLength("base", PhaseLength.Repeat(4)), PHASE to 1)
        check(PlanEdit.SetPhaseGap("base", 7), PHASE to 1)
        check(PlanEdit.SetSessionName("push", "Chest"), SESSION to 1)
        check(PlanEdit.SetSessionTime("push", 420), SESSION to 1)
        check(PlanEdit.SetNotes("press", "Slow"), BLOCK to 1)
        check(PlanEdit.SetCustomised("press", true), BLOCK to 1)
        check(PlanEdit.SetTargets("press", TargetField.REPS, mapOf("press-0" to 10.0)), SET to 1)
        check(PlanEdit.SwapExercise("fly", "other", null, null, tree().block("fly")!!.sets), BLOCK to 1, SET to 3)
        val sets = tree().block("press")!!.sets
        check(PlanEdit.ResizeSets("press", sets + sets.last().copy(id = "added")), SET to 1)

        // Order.
        check(PlanEdit.Reorder("strength", listOf("peak", "base")), PHASE to 2)
        check(PlanEdit.Reorder("base", listOf("base-d2", "base-d1")), DAY to 2)
        check(PlanEdit.Reorder("base-d1", listOf("pull", "push")), SESSION to 2)
        check(PlanEdit.Reorder("push", listOf("fly", "press")), BLOCK to 2)

        // Structure, with what is inside the part that changes.
        val program = tree()
        val block = PlanCopier.copy(program.block("press")!!) { "copy-${next++}" }
        check(PlanEdit.InsertBlock("pull", block, 0), BLOCK to 1, SET to 4)
        check(PlanEdit.DeleteBlock(block.id), BLOCK to 1, SET to 4)
        check(PlanEdit.RestoreBlock("pull", block, 0), BLOCK to 1, SET to 4)
        val session = Session("evening", null, null, emptyList())
        check(PlanEdit.InsertSession("base-d2", session, 1), SESSION to 1)
        check(PlanEdit.DeleteSession(session.id), SESSION to 1)
        check(PlanEdit.RestoreSession("base-d2", session, 1), SESSION to 1)
        val day = Day("extra", rest = false, sessions = listOf(Session("extra-s", null, null, emptyList())))
        check(PlanEdit.InsertDay("peak", day, 1), DAY to 1, SESSION to 1)
        check(PlanEdit.DeleteDay(day.id), DAY to 1, SESSION to 1)
        check(PlanEdit.RestoreDay("peak", day, 1), DAY to 1, SESSION to 1)
        check(PlanEdit.MakeRest(day.id), DAY to 1, SESSION to 1)
        check(PlanEdit.EndRest(day.id, day.sessions), DAY to 1, SESSION to 1)
        check(PlanEdit.MakeRest(day.id), DAY to 1, SESSION to 1)
        check(PlanEdit.MakeTraining(day.id, Session("fresh", null, null, emptyList())), DAY to 1, SESSION to 1)
        val peak = PlanCopier.copy(tree().phases.first { it.id == "peak" }) { "phase-${next++}" }
        check(PlanEdit.InsertPhase(peak, 2), PHASE to 1, DAY to 2, SESSION to 2)
        check(PlanEdit.DeletePhase(peak.id), PHASE to 1, DAY to 2, SESSION to 2)
        check(PlanEdit.RestorePhase(peak, 2), PHASE to 1, DAY to 2, SESSION to 2)

        runBlocking { writer.complete("strength").await() }
        assertThat(written()).isEqualTo(mapOf(PROGRAM to 1))
        runBlocking { writer.restart("strength").await() }
        assertThat(written()).isEqualTo(mapOf(PROGRAM to 1, RUN to 1))
    }

    private var next = 0

    // Design Performance: copy and delete of the large program take under 1 s on a device. The bound here is generous.
    @Test
    fun aLargeProgramIsCopiedAndDeletedWithinBounds() {
        data.insertLargeProgram()

        val copy = measureTime { runBlocking { checkNotNull(writer.copy("large").await()) } }
        val delete = measureTime { runBlocking { checkNotNull(writer.delete("large").await()) } }

        assertThat(copy).isLessThan(10.seconds)
        assertThat(delete).isLessThan(10.seconds)
    }
}
