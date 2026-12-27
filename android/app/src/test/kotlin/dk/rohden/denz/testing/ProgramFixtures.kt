package dk.rohden.denz.testing

import dk.rohden.denz.data.program.ProgramSetEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking

private const val DAYS = 7
private const val SESSIONS = 3
private const val BLOCKS = 10
private const val SETS = 6

/** A phase of [days] days, each with one empty session, in a stored program. */
fun MasterDataFixture.insertPhase(
    programId: String,
    id: String,
    position: Int,
    name: String?,
    days: Int = 1,
    lengthKind: String = "once",
    repeatCount: Int? = null,
    gapDays: Int = 0,
) {
    insertPhases(
        phaseRow(id, programId, position, name)
            .copy(lengthKind = lengthKind, repeatCount = repeatCount, gapDays = gapDays),
    )
    repeat(days) {
        insertDays(dayRow("$id-d$it", programId, id, it))
        insertSessions(sessionRow("$id-s$it", programId, "$id-d$it"))
    }
}

/** An active program with "Base" (7 days × 4, a week's break), "Build" (7 days × 3) and "Peak" (forever). */
fun MasterDataFixture.insertStrength() {
    insert(programRow("strength", "Strength", "active"))
    insertPhase("strength", "base", 0, "Base", days = 7, lengthKind = "repeat", repeatCount = 4, gapDays = 7)
    insertPhase("strength", "build", 1, "Build", days = 7, lengthKind = "repeat", repeatCount = 3)
    insertPhase("strength", "peak", 2, "Peak", days = 7, lengthKind = "forever")
}

/**
 * The reference large program of the design: [phases] phases of 7 days with 3 sessions of 10 blocks of 6 sets. The
 * sessions are named after their place, as in "P1 D1 S1".
 */
fun MasterDataFixture.insertLargeProgram(
    programId: String = "large",
    phases: Int = 3,
) {
    insert(programRow(programId, "Large"))
    val sets = mutableListOf<ProgramSetEntity>()
    repeat(phases) { phase ->
        val phaseId = "$programId-p$phase"
        insertPhases(phaseRow(phaseId, programId, phase, "Phase ${phase + 1}"))
        repeat(DAYS) { day ->
            val dayId = "$phaseId-d$day"
            insertDays(dayRow(dayId, programId, phaseId, day))
            repeat(SESSIONS) { session ->
                val sessionId = "$dayId-s$session"
                val name = "P${phase + 1} D${day + 1} S${session + 1}"
                insertSessions(sessionRow(sessionId, programId, dayId, session, name))
                val blocks =
                    List(BLOCKS) { blockRow("$sessionId-b$it", programId, sessionId, "exercise", it) }
                insertBlocks(*blocks.toTypedArray())
                blocks.forEach { block ->
                    repeat(SETS) { sets += setRow("${block.id}-x$it", programId, block.id, it) }
                }
            }
        }
    }
    runBlocking(Dispatchers.IO) { database.planDao().insertSets(sets) }
}
