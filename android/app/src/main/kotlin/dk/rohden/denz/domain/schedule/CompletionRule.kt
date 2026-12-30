package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength

data class ProjectedPhase(
    val id: String,
    val index: Int,
    val length: PhaseLength,
    val skipped: Boolean,
    val ended: Boolean,
    val hasPerformed: Boolean,
    val unresolvedSessionCount: Long,
    val firstUnresolvedSlot: SlotKey?,
    val sessionsPerIteration: Long,
    val repeatsForever: Boolean,
)

data class PhaseActionAvailability(
    val canEnd: Boolean = false,
    val canSkip: Boolean = false,
    val canRepeat: Boolean = false,
)

enum class SchedulePhaseAction {
    END,
    SKIP,
    REPEAT,
}

/** Counts unresolved occurrences without expanding the schedule to its full length. */
object CompletionRule {
    fun phases(
        skeleton: ScheduleSkeleton,
        runId: String,
        decisions: List<Decision>,
        performedOccurrences: Set<OccurrenceKey>,
        /** Slots the walk passed over, which are not part of the run. */
        notInRun: SlotsNotInRun = SlotsNotInRun(),
    ): List<ProjectedPhase> {
        val performed = performedOccurrences.filterTo(mutableSetOf()) { it.runId == runId }
        val context =
            PhaseProjectionContext(
                runId = runId,
                operations = with(SequenceWalker) { skeleton.phaseOperations(decisions, performed) },
                resolved = resolvedOccurrences(decisions, performed).filterTo(mutableSetOf()) { it.runId == runId },
                performed = performed,
                notInRun = notInRun,
            )
        return skeleton.phases.mapIndexed { index, phase -> phase.projected(index, context) }
    }

    fun isComplete(phases: List<ProjectedPhase>): Boolean =
        phases.none(ProjectedPhase::repeatsForever) && phases.all { it.unresolvedSessionCount == 0L }

    fun completesAfter(
        projection: Projection,
        decisions: List<Decision>,
    ): Boolean = CompletionAfter(projection).isCompleteAfter(decisions)

    /** The sessions the slot holds: none outside the phase's days and repeats or past where it was ended. */
    private fun SchedulePhase.sessionsIn(
        slot: SlotKey,
        iterations: Int?,
        end: EndCutoff?,
    ): List<ScheduleSession> {
        val day = days.firstOrNull { it.id == slot.dayId }
        return when {
            day == null || slot.phaseId != id || slot.iteration < 0 -> emptyList()
            iterations != null && slot.iteration >= iterations -> emptyList()
            end == null || slot.iteration < end.iteration -> day.sessions
            slot.iteration > end.iteration -> emptyList()
            else -> end.sessions(day)
        }
    }

    private fun SchedulePhase.firstUnresolvedSlot(
        context: PhaseProjectionContext,
        iterations: Int?,
        end: EndCutoff?,
    ): SlotKey? {
        val highestResolvedIteration =
            context.resolved.filter { it.slot.phaseId == id }.maxOfOrNull { it.slot.iteration } ?: -1
        val scanIterations = end?.iteration?.plus(1) ?: iterations ?: highestResolvedIteration + 2
        return (0 until scanIterations).firstNotNullOfOrNull { iteration ->
            days.firstNotNullOfOrNull { day ->
                val key = SlotKey(id, iteration, day.id)
                key.takeIf {
                    key !in context.notInRun &&
                        sessionsIn(key, iterations, end).any { session ->
                            OccurrenceKey(context.runId, key, session.id) !in context.resolved
                        }
                }
            }
        }
    }

    /** The sessions of a fixed-length or ended phase that its left out slots hold. */
    private fun SchedulePhase.notInRunCount(
        notInRun: SlotsNotInRun,
        iterations: Int?,
        end: EndCutoff?,
    ): Long =
        days.sumOf { day ->
            val whole = end?.iteration ?: checkNotNull(iterations)
            val cut = end?.takeIf { SlotKey(id, it.iteration, day.id) in notInRun }?.sessions(day)?.size ?: 0
            notInRun.countBefore(id, day.id, whole) * day.sessions.size.toLong() + cut
        }

    private data class PhaseProjectionContext(
        val runId: String,
        val operations: SequenceWalker.PhaseOperations,
        val resolved: Set<OccurrenceKey>,
        val performed: Set<OccurrenceKey>,
        val notInRun: SlotsNotInRun,
    )

    private fun SchedulePhase.projected(
        index: Int,
        context: PhaseProjectionContext,
    ): ProjectedPhase {
        val skipped = id in context.operations.skipped
        val end = context.operations.ended[id]
        val sessionCount = days.sumOf { it.sessions.size.toLong() }
        val iterations = iterationCount(context.operations.extraRepeats[id] ?: 0)
        val repeatsForever = !skipped && end == null && iterations == null
        val unresolved =
            if (skipped || repeatsForever) {
                0L
            } else {
                val planned =
                    if (end != null) {
                        sessionCount * end.iteration + days.sumOf { end.sessions(it).size.toLong() }
                    } else {
                        sessionCount * checkNotNull(iterations)
                    }
                val total = planned - notInRunCount(context.notInRun, iterations, end)
                val resolved =
                    context.resolved.count { occurrence ->
                        occurrence.slot !in context.notInRun &&
                            sessionsIn(occurrence.slot, iterations, end).any { it.id == occurrence.sessionId }
                    }
                (total - resolved).coerceAtLeast(0)
            }
        val nothingOpen = !repeatsForever && unresolved == 0L
        val firstUnresolved =
            if (skipped || sessionCount == 0L || nothingOpen) {
                null
            } else {
                firstUnresolvedSlot(context, iterations, end)
            }
        return ProjectedPhase(
            id = id,
            index = index,
            length = length,
            skipped = skipped,
            ended = end != null,
            hasPerformed =
                context.performed.any { occurrence ->
                    sessionsIn(occurrence.slot, iterations, end = null).any { it.id == occurrence.sessionId }
                },
            unresolvedSessionCount = if (repeatsForever) Long.MAX_VALUE else unresolved,
            firstUnresolvedSlot = firstUnresolved,
            sessionsPerIteration = sessionCount,
            repeatsForever = repeatsForever,
        )
    }

    private class CompletionAfter(
        private val projection: Projection,
    ) {
        private val remaining = projection.phases.associate { it.id to it.unresolvedSessionCount }.toMutableMap()
        private val forever = projection.phases.filter(ProjectedPhase::repeatsForever).mapTo(mutableSetOf()) { it.id }

        fun isCompleteAfter(decisions: List<Decision>): Boolean {
            decisions.forEach(::apply)
            return forever.isEmpty() && remaining.values.all { it == 0L }
        }

        private fun apply(decision: Decision) {
            when (decision) {
                is Decision.EndPhase -> {
                    dropPhase(decision.firstDroppedSlot.phaseId)
                }

                is Decision.SkipPhase -> {
                    dropPhase(decision.phaseId)
                }

                is Decision.SkipSession -> {
                    skipSession(decision)
                }

                is Decision.RepeatPhase -> {
                    repeatPhase(decision)
                }

                is Decision.MoveDay, is Decision.MoveSession, is Decision.StartAhead, is Decision.Unknown -> {}
            }
        }

        private fun dropPhase(phaseId: String) {
            remaining[phaseId] = 0
            forever.remove(phaseId)
        }

        private fun skipSession(decision: Decision.SkipSession) {
            val phaseId = decision.occurrence.slot.phaseId
            val count = remaining[phaseId]
            val status = projection.sessions.firstOrNull { it.occurrence == decision.occurrence }?.status
            val unresolved = status?.let { it != SessionStatus.DONE && it != SessionStatus.SKIPPED } == true
            if (count != null && count != Long.MAX_VALUE && unresolved) {
                remaining[phaseId] = (count - 1).coerceAtLeast(0)
            }
        }

        private fun repeatPhase(decision: Decision.RepeatPhase) {
            projection.phases
                .firstOrNull { it.id == decision.phaseId }
                ?.takeIf { !it.repeatsForever }
                ?.let { phase ->
                    remaining.computeIfPresent(phase.id) { _, count -> count + phase.sessionsPerIteration }
                }
        }
    }
}
