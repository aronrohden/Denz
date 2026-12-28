package dk.rohden.denz.domain.program

const val MAX_PHASES = 20
const val MAX_DAYS_PER_PHASE = 60
const val MAX_SESSIONS_PER_DAY = 5
const val MAX_BLOCKS_PER_SESSION = 40
const val MAX_SETS_PER_BLOCK = 50

fun canAddPhase(program: Program): Boolean = program.phases.size < MAX_PHASES

/** A program keeps at least one phase. */
fun canRemovePhase(program: Program): Boolean = program.phases.size > 1

fun canAddDay(phase: Phase): Boolean = phase.days.size < MAX_DAYS_PER_PHASE

/** A phase keeps at least one day. */
fun canRemoveDay(phase: Phase): Boolean = phase.days.size > 1

/** A training day keeps at least one session. */
fun canRemoveSession(day: Day): Boolean = day.sessions.size > 1

fun canAddSession(day: Day): Boolean = day.sessions.size < MAX_SESSIONS_PER_DAY

fun canAddBlock(session: Session): Boolean = session.blocks.size < MAX_BLOCKS_PER_SESSION

fun canAddSet(block: Block): Boolean = block.sets.size < MAX_SETS_PER_BLOCK

/** The sets of [kind] that fit beside the block's other sets. */
fun maxSets(
    block: Block,
    kind: SetKind,
): Int = MAX_SETS_PER_BLOCK - block.sets.count { it.kind != kind }

fun maxWorkingSets(block: Block): Int = maxSets(block, SetKind.Known.WORKING)

fun canRemoveSet(
    block: Block,
    set: PlanSet,
): Boolean = set.kind != SetKind.Known.WORKING || block.sets.count { it.kind == SetKind.Known.WORKING } > 1
