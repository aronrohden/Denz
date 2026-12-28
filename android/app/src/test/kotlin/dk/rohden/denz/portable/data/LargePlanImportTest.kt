package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.data.program.rows
import dk.rohden.denz.domain.portable.ProgramV3
import dk.rohden.denz.domain.portable.RoutineDayV3
import dk.rohden.denz.domain.portable.RoutineV3
import dk.rohden.denz.domain.portable.SessionV3
import dk.rohden.denz.domain.portable.formatReaders
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import dk.rohden.denz.testing.portableResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTimedValue

/** The reference large program, 630 blocks, through the real handlers. */
@RunWith(RobolectricTestRunner::class)
class LargePlanImportTest {
    private val queries = mutableListOf<String>()
    private val data = MasterDataFixture { synchronized(queries) { queries += it } }.apply { seed() }

    @After
    fun close() = data.close()

    @Test
    fun aLargeProgramIsSavedInGoodTimeWithEquipmentAndOptionsReadOnce() {
        val shared = formatReaders.getValue(3)(portableResource("v3/program.denz.json"))
        val block = shared.exerciseBlocks[0]
        val sets = List(6) { block.sets.last() }
        val file =
            shared.copy(
                exercises = listOf(shared.exercises[0]),
                exerciseBlocks = List(630) { block.copy(ref = "b$it", sets = sets) },
                sessions = List(63) { s -> SessionV3("s$s", blocks = List(10) { "b${s * 10 + it}" }) },
                routines =
                    List(3) { phase ->
                        RoutineV3(
                            "r$phase",
                            length = "once",
                            gapDays = 0,
                            days = List(7) { day -> RoutineDayV3(false, List(3) { "s${(phase * 7 + day) * 3 + it}" }) },
                        )
                    },
                programs = listOf(ProgramV3("p1", "Large", listOf("r0", "r1", "r2"))),
            )
        val plan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(file)) }
        synchronized(queries) { queries.clear() }

        val (result, time) = measureTimedValue { runBlocking(Dispatchers.IO) { data.importing.writer.write(plan) } }

        println("Import of 630 blocks: $time")
        assertThat(time).isLessThan(30.seconds)
        val read = synchronized(queries) { queries.toList() }
        val options = read.count { it.startsWith("SELECT") && "FROM exercise_equipment_option" in it }
        assertThat(options).isLessThan(5)
        val id = (result as ImportResult.Saved).receipt.rootId
        val rows = runBlocking { data.database.planDao().rows(id) }
        assertThat(rows.blocks.size).isEqualTo(630)
        assertThat(rows.sets.size).isEqualTo(3_780)
    }
}
