package dk.rohden.denz.domain.portable

import dk.rohden.denz.domain.exercise.NameResult
import dk.rohden.denz.domain.program.GAP_DAYS
import dk.rohden.denz.domain.program.MAX_BLOCKS_PER_SESSION
import dk.rohden.denz.domain.program.MAX_DAYS_PER_PHASE
import dk.rohden.denz.domain.program.MAX_PHASES
import dk.rohden.denz.domain.program.MAX_SESSIONS_PER_DAY
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.REPEAT_COUNT
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import dk.rohden.denz.domain.program.validateNotes
import dk.rohden.denz.domain.program.validatePlanName
import dk.rohden.denz.domain.program.validateProgramName

// The rules for programs, their phases and sessions, and for the blocks of a plan.

private val planRoots = setOf(UnitType.EXERCISE_BLOCK, UnitType.SESSION, UnitType.ROUTINE, UnitType.PROGRAM)

internal suspend fun Checks.plan(file: PortableFileV3) {
    val routines = file.routines.associateBy { it.ref }
    file.programs.forEach { program(it, routines) }
    val sessionRefs = file.sessions.mapTo(mutableSetOf()) { it.ref }
    file.routines.forEach { routine(it, sessionRefs) }
    val blockRefs = file.exerciseBlocks.mapTo(mutableSetOf()) { it.ref }
    file.sessions.forEach { session(it, blockRefs) }
    val rootType = file.root?.let { UnitType.fromCode(it.type) }
    // Other units drop what they do not use, so only plans have to account for every part.
    val hasPlans = rootType in planRoots || file.format == DEFAULTS_FORMAT
    if (hasPlans) singleParents(file)
    if (hasPlans) file.exerciseBlocks.forEach { plannedBlock(it) }
}

private suspend fun Checks.program(
    program: ProgramV3,
    routines: Map<String, RoutineV3>,
) {
    defaultKey(program.defaultKey, DefaultKeyPrefix.PROGRAM)
    val name = validateProgramName(program.name)
    check(InvalidCategory.TEXT, name is NameResult.Valid && program.name.hasNoRefusedCharacter())
    check(InvalidCategory.RANGE, program.phases.isNotEmpty())
    check(InvalidCategory.LIMIT, program.phases.size <= MAX_PHASES)
    check(InvalidCategory.REFERENCE, program.phases.all { it in routines })
    val earlier = program.phases.dropLast(1).mapNotNull(routines::get)
    check(InvalidCategory.RANGE, earlier.none { it.length == PhaseLength.Forever.code })
}

private suspend fun Checks.routine(
    routine: RoutineV3,
    sessionRefs: Set<String>,
) {
    planName(routine.name)
    val kinds = listOf(PhaseLength.Once.code, PhaseLength.Repeat.CODE, PhaseLength.Forever.code)
    check(InvalidCategory.CODE, routine.length in kinds)
    val repeats = routine.length == PhaseLength.Repeat.CODE
    check(InvalidCategory.RANGE, if (repeats) routine.repeatCount in REPEAT_COUNT else routine.repeatCount == null)
    check(InvalidCategory.RANGE, routine.gapDays in GAP_DAYS)
    check(InvalidCategory.RANGE, routine.length != PhaseLength.Forever.code || routine.gapDays == 0)
    check(InvalidCategory.RANGE, routine.days.isNotEmpty())
    check(InvalidCategory.LIMIT, routine.days.size <= MAX_DAYS_PER_PHASE)
    routine.days.forEach { day ->
        check(InvalidCategory.RANGE, day.sessions.isEmpty() == day.rest)
        check(InvalidCategory.LIMIT, day.sessions.size <= MAX_SESSIONS_PER_DAY)
        check(InvalidCategory.REFERENCE, day.sessions.all { it in sessionRefs })
    }
}

private suspend fun Checks.session(
    session: SessionV3,
    blockRefs: Set<String>,
) {
    planName(session.name)
    check(InvalidCategory.RANGE, session.timeOfDayMinutes?.let { it in TIME_OF_DAY_MINUTES } != false)
    check(InvalidCategory.LIMIT, session.blocks.size <= MAX_BLOCKS_PER_SESSION)
    check(InvalidCategory.REFERENCE, session.blocks.all { it in blockRefs })
}

private suspend fun Checks.planName(name: String?) =
    check(
        InvalidCategory.TEXT,
        name == null || (validatePlanName(name) is NameResult.Valid && name.hasNoRefusedCharacter()),
    )

private suspend fun Checks.singleParents(file: PortableFileV3) {
    val used =
        listOfNotNull(file.root?.ref) +
            file.programs.flatMap { it.phases } +
            file.routines.flatMap { routine -> routine.days.flatMap { it.sessions } } +
            file.sessions.flatMap { it.blocks }
    val uses = used.groupingBy { it }.eachCount()
    // The programs of the default content are roots of their own.
    val items =
        file.programs
            .map { it.ref }
            .takeUnless { file.format == DEFAULTS_FORMAT }
            .orEmpty() +
            file.routines.map { it.ref } +
            file.sessions.map { it.ref } +
            file.exerciseBlocks.map { it.ref }
    check(InvalidCategory.REFERENCE, items.all { uses[it] == 1 })
}

private suspend fun Checks.plannedBlock(block: ExerciseBlockV1) {
    check(InvalidCategory.RANGE, block.sets.any { it.kind == SetKind.WORKING.code })
    check(InvalidCategory.TEXT, block.notes?.let { validateNotes(it) is NameResult.Valid } != false)
}
