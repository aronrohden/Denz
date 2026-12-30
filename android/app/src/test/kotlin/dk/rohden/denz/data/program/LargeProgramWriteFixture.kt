package dk.rohden.denz.data.program

import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow

private const val BLOCK = "ph1d3s1b4"

/** The reference large program of 630 blocks and 3 780 sets. */
internal fun MasterDataFixture.insertProgramForFieldWrites() {
    insert(programRow("p", "Large"))
    val phases = List(3) { phaseRow("ph$it", "p", it) }
    val days = phases.flatMap { phase -> List(7) { dayRow("${phase.id}d$it", "p", phase.id, it) } }
    val sessions = days.flatMap { day -> List(3) { sessionRow("${day.id}s$it", "p", day.id, it) } }
    val blocks =
        sessions.flatMap { session -> List(10) { blockRow("${session.id}b$it", "p", session.id, "e", it) } }
    val sets = blocks.flatMap { block -> List(6) { setRow("${block.id}x$it", "p", block.id, it) } }
    insertPhases(*phases.toTypedArray())
    insertDays(*days.toTypedArray())
    insertSessions(*sessions.toTypedArray())
    insertBlocks(*blocks.toTypedArray())
    insertSets(*sets.toTypedArray())
}

/** A change of the weights of one block's sets, different for each [run]. */
internal fun weightEdit(run: Int): PlanEdit =
    PlanEdit.SetTargets(BLOCK, TargetField.WEIGHT, List(6) { "${BLOCK}x$it" }.associateWith { 61.0 + run })
