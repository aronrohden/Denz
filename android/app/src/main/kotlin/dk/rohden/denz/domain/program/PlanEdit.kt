package dk.rohden.denz.domain.program

/**
 * One change a user makes to a plan, as the editor shows it before it is stored. Applying an edit again changes
 * nothing, so that it can be laid over a plan that already has it.
 */
sealed interface PlanEdit {
    fun apply(program: Program): Program

    /** What takes this edit back, from the plan it is applied to. */
    fun inverse(before: Program): PlanEdit

    sealed interface PhaseEdit : PlanEdit

    sealed interface DayEdit : PlanEdit

    sealed interface SessionEdit : PlanEdit

    sealed interface BlockEdit : PlanEdit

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
    ) : PhaseEdit {
        override fun apply(program: Program) = program.withPhaseAt(phase, index)

        override fun inverse(before: Program) = DeletePhase(phase.id)
    }

    /** Takes the phase away with everything in it. */
    data class DeletePhase(
        val phaseId: String,
    ) : PhaseEdit {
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
    ) : PhaseEdit {
        override fun apply(program: Program) = program.withPhaseAt(phase, index)

        override fun inverse(before: Program) = DeletePhase(phase.id)
    }

    data class SetPhaseName(
        val phaseId: String,
        /** Null shows the number. */
        val name: String?,
    ) : PhaseEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(name = name) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseName(phaseId, it.name) }
    }

    data class SetPhaseLength(
        val phaseId: String,
        val length: PhaseLength,
    ) : PhaseEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(length = length) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseLength(phaseId, it.length) }
    }

    data class SetPhaseGap(
        val phaseId: String,
        val gapDays: Int,
    ) : PhaseEdit {
        override fun apply(program: Program) = program.withPhase(phaseId) { it.copy(gapDays = gapDays) }

        override fun inverse(before: Program) = before.inverseForPhase(phaseId) { SetPhaseGap(phaseId, it.gapDays) }
    }

    /** A day whose ids are all new, as one that is added or a copy. */
    data class InsertDay(
        val phaseId: String,
        val day: Day,
        val index: Int,
    ) : DayEdit {
        override fun apply(program: Program) = program.withDayAt(phaseId, day, index)

        override fun inverse(before: Program) = DeleteDay(day.id)
    }

    data class DeleteDay(
        val dayId: String,
    ) : DayEdit {
        override fun apply(program: Program) =
            program.copy(
                phases = program.phases.map { phase -> phase.copy(days = phase.days.filter { it.id != dayId }) },
            )

        override fun inverse(before: Program): PlanEdit {
            val phase = before.phaseOfDay(dayId) ?: return Batch(emptyList())
            val index = phase.days.indexOfFirst { it.id == dayId }
            return RestoreDay(phase.id, phase.days[index], index)
        }
    }

    /** Brings back a deleted day with exactly what it had. */
    data class RestoreDay(
        val phaseId: String,
        val day: Day,
        val index: Int,
    ) : DayEdit {
        override fun apply(program: Program) = program.withDayAt(phaseId, day, index)

        override fun inverse(before: Program) = DeleteDay(day.id)
    }

    /** Makes a day a rest day, which takes its sessions away. */
    data class MakeRest(
        val dayId: String,
    ) : DayEdit {
        override fun apply(program: Program) = program.withDay(dayId) { it.copy(rest = true, sessions = emptyList()) }

        override fun inverse(before: Program): PlanEdit =
            before.day(dayId)?.let { EndRest(dayId, it.sessions) } ?: Batch(emptyList())
    }

    /** Takes a rest day back with exactly the sessions it had. */
    data class EndRest(
        val dayId: String,
        val sessions: List<Session>,
    ) : DayEdit {
        override fun apply(program: Program) = program.withDay(dayId) { it.copy(rest = false, sessions = sessions) }

        override fun inverse(before: Program) = MakeRest(dayId)
    }

    /** Turns a rest day into a training day, which gets [session] when it has none. */
    data class MakeTraining(
        val dayId: String,
        val session: Session,
    ) : DayEdit {
        override fun apply(program: Program) =
            program.withDay(dayId) {
                if (it.rest) it.copy(rest = false, sessions = it.sessions.ifEmpty { listOf(session) }) else it
            }

        override fun inverse(before: Program) = MakeRest(dayId)
    }

    /** A session whose ids are all new, as one that is added or a copy. */
    data class InsertSession(
        val dayId: String,
        val session: Session,
        val index: Int,
    ) : SessionEdit {
        override fun apply(program: Program) = program.withSessionAt(dayId, session, index)

        override fun inverse(before: Program) = DeleteSession(session.id)
    }

    data class DeleteSession(
        val sessionId: String,
    ) : SessionEdit {
        override fun apply(program: Program) =
            program.mapDays { day -> day.copy(sessions = day.sessions.filter { it.id != sessionId }) }

        override fun inverse(before: Program): PlanEdit {
            val day = before.dayOfSession(sessionId) ?: return Batch(emptyList())
            val index = day.sessions.indexOfFirst { it.id == sessionId }
            return RestoreSession(day.id, day.sessions[index], index)
        }
    }

    /** Brings back a deleted session with exactly what it had. */
    data class RestoreSession(
        val dayId: String,
        val session: Session,
        val index: Int,
    ) : SessionEdit {
        override fun apply(program: Program) = program.withSessionAt(dayId, session, index)

        override fun inverse(before: Program) = DeleteSession(session.id)
    }

    data class SetSessionName(
        val sessionId: String,
        /** Null shows the number. */
        val name: String?,
    ) : SessionEdit {
        override fun apply(program: Program) = program.withSession(sessionId) { it.copy(name = name) }

        override fun inverse(before: Program) =
            before.session(sessionId)?.let { SetSessionName(sessionId, it.name) } ?: Batch(emptyList())
    }

    data class SetSessionTime(
        val sessionId: String,
        /** Minutes after midnight. Null has no time. */
        val minutes: Int?,
    ) : SessionEdit {
        override fun apply(program: Program) = program.withSession(sessionId) { it.copy(timeOfDayMinutes = minutes) }

        override fun inverse(before: Program) =
            before.session(sessionId)?.let { SetSessionTime(sessionId, it.timeOfDayMinutes) } ?: Batch(emptyList())
    }

    /** A block whose ids are all new, as one that is added or a copy. */
    data class InsertBlock(
        val sessionId: String,
        val block: Block,
        val index: Int,
    ) : BlockEdit {
        override fun apply(program: Program) = program.withBlockAt(sessionId, block, index)

        override fun inverse(before: Program) = DeleteBlock(block.id)
    }

    data class DeleteBlock(
        val blockId: String,
    ) : BlockEdit {
        override fun apply(program: Program) =
            program.mapSessions { session -> session.copy(blocks = session.blocks.filter { it.id != blockId }) }

        override fun inverse(before: Program): PlanEdit {
            val session = before.sessionOfBlock(blockId) ?: return Batch(emptyList())
            val index = session.blocks.indexOfFirst { it.id == blockId }
            return RestoreBlock(session.id, session.blocks[index], index)
        }
    }

    /** Brings back a deleted block with exactly what it had. */
    data class RestoreBlock(
        val sessionId: String,
        val block: Block,
        val index: Int,
    ) : BlockEdit {
        override fun apply(program: Program) = program.withBlockAt(sessionId, block, index)

        override fun inverse(before: Program) = DeleteBlock(block.id)
    }

    /** Plans another exercise. [sets] are the block's sets with the targets they have afterwards. */
    data class SwapExercise(
        val blockId: String,
        val exerciseId: String,
        /** Null while the exercise is missing. */
        val exercise: PlanExercise?,
        val optionId: String?,
        val sets: List<PlanSet>,
    ) : BlockEdit {
        override fun apply(program: Program) =
            program.withBlock(blockId) { block ->
                val targets = sets.associateBy { it.id }
                block.copy(
                    exerciseId = exerciseId,
                    exercise = exercise,
                    optionId = optionId,
                    effectiveOptionId = exercise.effectiveOptionId(optionId),
                    sets =
                        block.sets.map { set ->
                            val target = targets[set.id] ?: return@map set
                            set.copy(
                                reps = target.reps,
                                weightKg = target.weightKg,
                                durationSeconds = target.durationSeconds,
                                distanceM = target.distanceM,
                                effectiveCooldownSeconds = set.cooldownSeconds ?: exercise?.cooldownSeconds,
                            )
                        },
                )
            }

        override fun inverse(before: Program): PlanEdit =
            before.block(blockId)?.let { SwapExercise(blockId, it.exerciseId, it.exercise, it.optionId, it.sets) }
                ?: Batch(emptyList())
    }

    /** One target of some sets of a block, by set id. */
    data class SetTargets(
        val blockId: String,
        val field: TargetField,
        val values: Map<String, Double?>,
    ) : BlockEdit {
        override fun apply(program: Program) =
            program.withBlock(blockId) { block ->
                block.copy(
                    sets =
                        block.sets.map {
                            if (it.id !in values) return@map it
                            val set = field.set(it, values[it.id])
                            set.copy(
                                effectiveCooldownSeconds = set.cooldownSeconds ?: block.exercise?.cooldownSeconds,
                            )
                        },
                )
            }

        override fun inverse(before: Program): PlanEdit {
            val sets =
                before
                    .block(blockId)
                    ?.sets
                    .orEmpty()
                    .filter { it.id in values }
            return SetTargets(blockId, field, sets.associate { it.id to field.get(it) })
        }
    }

    /** The sets of one [kind] that a block has afterwards. Sets that stay keep their targets. */
    data class ResizeSets(
        val blockId: String,
        val sets: List<PlanSet>,
        val kind: SetKind = SetKind.Known.WORKING,
    ) : BlockEdit {
        override fun apply(program: Program) =
            program.withBlock(blockId) { block ->
                val all = block.sets.filter { it.kind != kind } + sets
                block.copy(sets = all.sortedBy { it.kind != SetKind.Known.WARMUP })
            }

        override fun inverse(before: Program): PlanEdit {
            val sets = before.block(blockId)?.sets.orEmpty()
            return ResizeSets(blockId, sets.filter { it.kind == kind }, kind)
        }
    }

    /** Whether the block's sets are edited one by one. */
    data class SetCustomised(
        val blockId: String,
        val customised: Boolean,
    ) : BlockEdit {
        override fun apply(program: Program) = program.withBlock(blockId) { it.copy(customised = customised) }

        override fun inverse(before: Program) =
            before.block(blockId)?.let { SetCustomised(blockId, it.customised) } ?: Batch(emptyList())
    }

    data class SetNotes(
        val blockId: String,
        val notes: String?,
    ) : BlockEdit {
        override fun apply(program: Program) = program.withBlock(blockId) { it.copy(notes = notes) }

        override fun inverse(before: Program) =
            before.block(blockId)?.let { SetNotes(blockId, it.notes) } ?: Batch(emptyList())
    }

    /**
     * The new order of the children of [parentId], which are phases, the days of a phase, the sessions of a day or the
     * blocks of a session.
     * A child that is not named stays after those that are.
     */
    data class Reorder(
        val parentId: String,
        val orderedIds: List<String>,
    ) : PlanEdit {
        override fun apply(program: Program): Program {
            val places = orderedIds.withIndex().associate { it.value to it.index }

            fun place(id: String) = places[id] ?: places.size

            return if (parentId == program.id) {
                program.copy(phases = program.phases.sortedBy { place(it.id) })
            } else {
                program.copy(
                    phases =
                        program.phases.map { phase ->
                            val days =
                                if (phase.id == parentId) phase.days.sortedBy { place(it.id) } else phase.days
                            phase.copy(
                                days =
                                    days.map { day ->
                                        if (day.id == parentId) {
                                            day.copy(sessions = day.sessions.sortedBy { place(it.id) })
                                        } else {
                                            day.copy(
                                                sessions =
                                                    day.sessions.map { session ->
                                                        if (session.id == parentId) {
                                                            session.copy(
                                                                blocks = session.blocks.sortedBy { place(it.id) },
                                                            )
                                                        } else {
                                                            session
                                                        }
                                                    },
                                            )
                                        }
                                    },
                            )
                        },
                )
            }
        }

        override fun inverse(before: Program): PlanEdit {
            val children =
                if (parentId == before.id) {
                    before.phases.map { it.id }
                } else {
                    before.phases
                        .firstOrNull { it.id == parentId }
                        ?.days
                        ?.map { it.id }
                        ?: before.day(parentId)?.sessions?.map { it.id }
                        ?: before.session(parentId)?.blocks?.map { it.id }
                }
            return Reorder(parentId, children.orEmpty())
        }
    }
}

private fun Program.withPhaseAt(
    phase: Phase,
    index: Int,
) = copy(phases = phases.placedAt(phase, index, Phase::id))

private fun Program.withPhase(
    phaseId: String,
    change: (Phase) -> Phase,
) = copy(phases = phases.map { if (it.id == phaseId) change(it) else it })

private fun Program.inverseForPhase(
    phaseId: String,
    inverse: (Phase) -> PlanEdit,
): PlanEdit = phases.firstOrNull { it.id == phaseId }?.let(inverse) ?: PlanEdit.Batch(emptyList())

private fun <T> List<T>.placedAt(
    item: T,
    index: Int,
    id: (T) -> String,
): List<T> {
    val others = filter { id(it) != id(item) }
    val place = index.coerceIn(0, others.size)
    return others.take(place) + item + others.drop(place)
}

internal fun Program.mapDays(change: (Day) -> Day) =
    copy(phases = phases.map { phase -> phase.copy(days = phase.days.map(change)) })

private fun Program.withDay(
    dayId: String,
    change: (Day) -> Day,
) = mapDays { if (it.id == dayId) change(it) else it }

private fun Program.withDayAt(
    phaseId: String,
    day: Day,
    index: Int,
) = withPhase(phaseId) { phase -> phase.copy(days = phase.days.placedAt(day, index, Day::id)) }

private fun Program.withSession(
    sessionId: String,
    change: (Session) -> Session,
) = mapDays { day -> day.copy(sessions = day.sessions.map { if (it.id == sessionId) change(it) else it }) }

private fun Program.withSessionAt(
    dayId: String,
    session: Session,
    index: Int,
) = withDay(dayId) { it.copy(sessions = it.sessions.placedAt(session, index, Session::id)) }

private fun Program.withBlockAt(
    sessionId: String,
    block: Block,
    index: Int,
) = withSession(sessionId) { it.copy(blocks = it.blocks.placedAt(block, index, Block::id)) }
