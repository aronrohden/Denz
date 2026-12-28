package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isLessThan
import assertk.assertions.isTrue
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTime

/** A change of one field in the reference large program of 630 blocks and 3 780 sets. */
@RunWith(RobolectricTestRunner::class)
class LargeProgramWriteTest {
    private val queries = mutableListOf<String>()
    private val data = MasterDataFixture { synchronized(queries) { queries += it } }

    @After
    fun close() = data.close()

    private fun insertLargeProgram() {
        data.insert(programRow("p", "Large"))
        val phases = List(3) { phaseRow("ph$it", "p", it) }
        val days = phases.flatMap { phase -> List(7) { dayRow("${phase.id}d$it", "p", phase.id, it) } }
        val sessions = days.flatMap { day -> List(3) { sessionRow("${day.id}s$it", "p", day.id, it) } }
        val blocks =
            sessions.flatMap { session -> List(10) { blockRow("${session.id}b$it", "p", session.id, "e", it) } }
        val sets = blocks.flatMap { block -> List(6) { setRow("${block.id}x$it", "p", block.id, it) } }
        data.insertPhases(*phases.toTypedArray())
        data.insertDays(*days.toTypedArray())
        data.insertSessions(*sessions.toTypedArray())
        data.insertBlocks(*blocks.toTypedArray())
        data.insertSets(*sets.toTypedArray())
    }

    @Test
    fun aChangeOfOneFieldReadsOnlyTheSetsOfItsBlockAndIsQuick() {
        insertLargeProgram()
        val block = "ph1d3s1b4"
        synchronized(queries) { queries.clear() }

        val times =
            List(9) { run ->
                val values = List(6) { "${block}x$it" }.associateWith { 61.0 + run }
                val edit = PlanEdit.SetTargets(block, TargetField.WEIGHT, values)
                measureTime { assertThat(runBlocking { data.planWriter.write("p", edit).await() }).isTrue() }
            }.sorted()

        println("Field write in the large program: ${times[4]}")
        assertThat(times[4]).isLessThan(250.milliseconds)
        val wholeProgram =
            synchronized(queries) { queries.filter { "FROM program_set WHERE program_id" in it } }
        assertThat(wholeProgram).isEmpty()
    }
}
