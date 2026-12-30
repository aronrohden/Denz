package dk.rohden.denz.programs.ui

import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.program.BlockRow
import dk.rohden.denz.domain.program.DayRow
import dk.rohden.denz.domain.program.PhaseRow
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanExercise
import dk.rohden.denz.domain.program.PlanRows
import dk.rohden.denz.domain.program.PlanTreeBuilder
import dk.rohden.denz.domain.program.ProgramRow
import dk.rohden.denz.domain.program.SessionRow
import dk.rohden.denz.domain.program.SetRow
import dk.rohden.denz.domain.program.mapSessions
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryMuscle
import dk.rohden.denz.recovery.ui.RecoveryPresentation
import dk.rohden.denz.recovery.ui.RefusalUiState
import kotlinx.coroutines.flow.flowOf
import java.util.Locale
import kotlin.random.Random

/** The reference large program: 3 phases of 7 days with 3 sessions of 10 blocks of 6 sets. */
internal fun largeProgramRows(): PlanRows {
    val phases = List(3) { PhaseRow("p$it", it, null, "once", null, 0) }
    val days = phases.flatMap { phase -> List(7) { DayRow("${phase.id}d$it", phase.id, it, rest = false) } }
    val sessions = days.flatMap { day -> List(3) { SessionRow("${day.id}s$it", day.id, it, null, null) } }
    val blocks =
        sessions.flatMap { session ->
            List(10) { BlockRow("${session.id}b$it", session.id, it, "exercise", null, null, false) }
        }
    val sets =
        blocks.flatMap { block ->
            List(6) { SetRow("${block.id}x$it", block.id, it, "working", 8, 60.0, null, null, null) }
        }
    val random = Random(1)
    return PlanRows(
        program = ProgramRow("p", "Large", "draft", null, null),
        phases = phases,
        days = days.shuffled(random),
        sessions = sessions.shuffled(random),
        blocks = blocks.shuffled(random),
        sets = sets.shuffled(random),
    )
}

/** Maps the program to the screen's state with every phase open, and gives the number of its items. */
internal fun programMapping(rows: PlanRows): () -> Int {
    val program = checkNotNull(PlanTreeBuilder.build(rows))
    val state = PlanState(loaded = true, overlay = PlanOverlay(stored = program))
    val view = PhaseView(open = program.phases.map { it.id }.toSet())
    return {
        programUiState(
            state,
            NameField(),
            NameField(),
            view,
            EditorUiContext(SessionSheets(), RecoveryPresentation()),
        ) { _, _ -> SessionTexts() }.items.size
    }
}

/** Asks the refuse gate about a reorder of a typical program's first day, which it refuses. */
internal fun typicalProgramRefusal(): suspend (Long) -> RefusalUiState? {
    val exercise =
        PlanExercise(
            "exercise",
            cooldownSeconds = 90.0,
            options = emptyList(),
            trackingType = TrackingType.Known.REPS_WEIGHT,
            name = ExerciseName("", "Exercise", "Exercise"),
        )
    val before =
        checkNotNull(PlanTreeBuilder.build(typicalProgramRows())).mapSessions { session ->
            session.copy(blocks = session.blocks.map { it.copy(exercise = exercise) })
        }
    val inputs =
        RecoveryInputs.create(
            muscles = listOf(RecoveryMuscle("chest", "Chest", 48)),
            exerciseTags = mapOf("exercise" to listOf("chest")),
            mode = RecoveryMode.REFUSE,
        )
    val firstDay =
        before.phases
            .first()
            .days
            .first()
    val edit = PlanEdit.Reorder(firstDay.id, firstDay.sessions.map { it.id }.reversed())
    val gate = RecoveryRefusalGate(RecoveryEvaluator(), { flowOf(inputs) }, { Locale.US })
    return { promptId -> gate.refusalFor(before, edit, promptId) }
}

private fun typicalProgramRows(): PlanRows {
    val phases = List(3) { PhaseRow("p$it", it, null, "once", null, 0) }
    val days = phases.flatMap { phase -> List(7) { DayRow("${phase.id}d$it", phase.id, it, rest = false) } }
    val sessions = days.flatMap { day -> List(2) { SessionRow("${day.id}s$it", day.id, it, null, null) } }
    val blocks =
        sessions.flatMap { session ->
            List(8) { BlockRow("${session.id}b$it", session.id, it, "exercise", null, null, false) }
        }
    val sets = blocks.map { block -> SetRow("${block.id}x0", block.id, 0, "working", 8, 60.0, null, null, null) }
    return PlanRows(
        program = ProgramRow("p", "Typical", "draft", null, null),
        phases = phases,
        days = days,
        sessions = sessions,
        blocks = blocks,
        sets = sets,
    )
}
