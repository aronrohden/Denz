package dk.rohden.denz.domain.program

/**
 * One change a user makes to a plan, as the editor shows it before it is stored. Applying an edit again changes
 * nothing, so that it can be laid over a plan that already has it.
 */
sealed interface PlanEdit {
    fun apply(program: Program): Program

    /** What takes this edit back, from the plan it is applied to. */
    fun inverse(before: Program): PlanEdit

    /** Edits that are stored together or not at all. */
    data class Batch(
        val edits: List<PlanEdit>,
    ) : PlanEdit {
        override fun apply(program: Program) = edits.fold(program) { plan, edit -> edit.apply(plan) }

        override fun inverse(before: Program): PlanEdit {
            var plan = before
            val inverses =
                edits.map { edit ->
                    val inverse = edit.inverse(plan)
                    plan = edit.apply(plan)
                    inverse
                }
            return Batch(inverses.asReversed())
        }
    }

    data class SetProgramName(
        val name: String,
    ) : PlanEdit {
        override fun apply(program: Program) = program.copy(name = name)

        override fun inverse(before: Program) = SetProgramName(before.name)
    }

    /** A phase whose ids are all new, as one that is added or a copy. */
    data class InsertPhase(
        val phase: Phase,
        val index: Int,
    ) : PlanEdit {
        override fun apply(program: Program) = program.withPhaseAt(phase, index)

        override fun inverse(before: Program) = DeletePhase(phase.id)
    }

    /** Takes the phase away with everything in it. */
    data class DeletePhase(
        val phaseId: String,
    ) : PlanEdit {
        override fun apply(program: Program) = program.copy(phases = program.phases.filter { it.id != phaseId })

        override fun inverse(before: Program): PlanEdit {
            val index = before.phases.indexOfFirst { it.id == phaseId }
            return if (index < 0) Batch(emptyList()) else RestorePhase(before.phases[index], index)
        }
    }

    /** Brings back a deleted phase with exactly what it had. */
    data class RestorePhase(
        val phase: Phase,
        val index: Int,
    ) : PlanEdit {
        override fun apply(program: Program) = program.withPhaseAt(phase, index)

        override fun inverse(before: Program) = DeletePhase(phase.id)
    }

    data class SetPhaseName(
        val phaseId: String,
        /** Null shows the number. */
        val name: String?,
    ) : PlanEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(name = name) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseName(phaseId, it.name) }
    }

    data class SetPhaseLength(
        val phaseId: String,
        val length: PhaseLength,
    ) : PlanEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(length = length) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseLength(phaseId, it.length) }
    }

    data class SetPhaseGap(
        val phaseId: String,
        val gapDays: Int,
    ) : PlanEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(gapDays = gapDays) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseGap(phaseId, it.gapDays) }
    }

    /** The new order of the children of [parentId]. A child that is not named stays after those that are. */
    data class Reorder(
        val parentId: String,
        val orderedIds: List<String>,
    ) : PlanEdit {
        override fun apply(program: Program): Program {
            if (parentId != program.id) return program
            val places = orderedIds.withIndex().associate { it.value to it.index }
            return program.copy(phases = program.phases.sortedBy { places[it.id] ?: places.size })
        }

        override fun inverse(before: Program) = Reorder(parentId, before.phases.map { it.id })
    }
}

private fun Program.withPhaseAt(
    phase: Phase,
    index: Int,
): Program {
    val others = phases.filter { it.id != phase.id }
    val place = index.coerceIn(0, others.size)
    return copy(phases = others.take(place) + phase + others.drop(place))
}

private fun Program.withPhase(
    phaseId: String,
    change: (Phase) -> Phase,
) = copy(phases = phases.map { if (it.id == phaseId) change(it) else it })

private fun Program.inverseForPhase(
    phaseId: String,
    inverse: (Phase) -> PlanEdit,
): PlanEdit = phases.firstOrNull { it.id == phaseId }?.let(inverse) ?: PlanEdit.Batch(emptyList())
