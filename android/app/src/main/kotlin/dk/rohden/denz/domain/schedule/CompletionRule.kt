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
    ): List<ProjectedPhase> {
        val operations = with(SequenceWalker) { skeleton.phaseOperations(decisions) }
        val context =
            PhaseProjectionContext(
                runId = runId,
                operations = operations,
                resolved = resolvedOccurrences(decisions, performedOccurrences),
                performed = performedOccurrences,
            )
        return skeleton.phases.mapIndexed { index, phase -> phase.projected(index, context) }
    }

    fun isComplete(phases: List<ProjectedPhase>): Boolean =
        phases.none(ProjectedPhase::repeatsForever) && phases.all { it.unresolvedSessionCount == 0L }

    fun completesAfter(
        projection: Projection,
        decisions: List<Decision>,
    ): Boolean = CompletionAfter(projection).isCompleteAfter(decisions)

    private fun SchedulePhase.sessionCountBefore(cutoff: SlotKey): Long {
        val cutoffDay = days.indexOfFirst { it.id == cutoff.dayId }
        if (cutoffDay < 0) return 0
        val priorIterations = days.sumOf { it.sessions.size.toLong() } * cutoff.iteration
        return priorIterations + days.take(cutoffDay).sumOf { it.sessions.size.toLong() }
    }

    private fun SchedulePhase.contains(
        occurrence: OccurrenceKey,
        extraRepeats: Int,
    ): Boolean {
        val iterations = iterationCount(extraRepeats)
        val slot = occurrence.slot
        return slot.phaseId == id &&
            days.any { day ->
                day.id == slot.dayId && day.sessions.any { it.id == occurrence.sessionId }
            } && slot.iteration >= 0 && (iterations == null || slot.iteration < iterations)
    }

    private fun SchedulePhase.isBefore(
        slot: SlotKey,
        cutoff: SlotKey,
    ): Boolean {
        if (slot.iteration != cutoff.iteration) return slot.iteration < cutoff.iteration
        val index = days.indexOfFirst { it.id == slot.dayId }
        val cutoffIndex = days.indexOfFirst { it.id == cutoff.dayId }
        return index >= 0 && cutoffIndex >= 0 && index < cutoffIndex
    }

    private fun SchedulePhase.firstUnresolvedSlot(
        runId: String,
        repeats: Int,
        end: SlotKey?,
        resolved: Set<OccurrenceKey>,
    ): SlotKey? {
        val iterations = iterationCount(repeats)
        val resolvedForPhase = resolved.filter { it.runId == runId && it.slot.phaseId == id }
        val highestResolvedIteration = resolvedForPhase.maxOfOrNull { it.slot.iteration } ?: -1
        val scanIterations = end?.iteration?.plus(1) ?: iterations ?: highestResolvedIteration + 2
        return (0 until scanIterations).firstNotNullOfOrNull { iteration ->
            days.firstNotNullOfOrNull { day ->
                val key = SlotKey(id, iteration, day.id)
                key.takeIf {
                    (end == null || isBefore(key, end)) &&
                        day.sessions.any { session -> OccurrenceKey(runId, key, session.id) !in resolved }
                }
            }
        }
    }

    private val decisionOrder = compareBy<Decision>(Decision::createdAt, Decision::id)

    private data class PhaseProjectionContext(
        val runId: String,
        val operations: SequenceWalker.PhaseOperations,
        val resolved: Set<OccurrenceKey>,
        val performed: Set<OccurrenceKey>,
    )

    private fun SchedulePhase.projected(
        index: Int,
        context: PhaseProjectionContext,
    ): ProjectedPhase {
        val extraRepeats = context.operations.extraRepeats[id] ?: 0
        val skipped = id in context.operations.skipped
        val end = context.operations.ended[id]
        val sessionCount = days.sumOf { it.sessions.size.toLong() }
        val iterations = iterationCount(extraRepeats)
        val repeatsForever = !skipped && end == null && iterations == null
        val total =
            when {
                skipped -> 0L
                end != null -> sessionCountBefore(end.firstDroppedSlot)
                iterations != null -> sessionCount * iterations
                else -> Long.MAX_VALUE
            }
        val resolvedCount =
            context.resolved.count { occurrence ->
                occurrence.isResolvedIn(this, context, extraRepeats, end)
            }
        val unresolved = (total - resolvedCount).coerceAtLeast(0)
        val firstUnresolved =
            if (skipped || sessionCount == 0L || unresolved == 0L) {
                null
            } else {
                firstUnresolvedSlot(context.runId, extraRepeats, end?.firstDroppedSlot, context.resolved)
            }
        return ProjectedPhase(
            id = id,
            index = index,
            length = length,
            skipped = skipped,
            ended = end != null,
            hasPerformed = context.performed.any { it.belongsTo(context.runId, this, extraRepeats) },
            unresolvedSessionCount = if (repeatsForever) Long.MAX_VALUE else unresolved,
            firstUnresolvedSlot = firstUnresolved,
            sessionsPerIteration = sessionCount,
            repeatsForever = repeatsForever,
        )
    }

    private fun OccurrenceKey.isResolvedIn(
        phase: SchedulePhase,
        context: PhaseProjectionContext,
        extraRepeats: Int,
        end: Decision.EndPhase?,
    ): Boolean =
        when {
            runId != context.runId -> false
            slot.phaseId != phase.id -> false
            !phase.contains(this, extraRepeats) -> false
            end == null -> true
            else -> phase.isBefore(slot, end.firstDroppedSlot)
        }

    private fun OccurrenceKey.belongsTo(
        runId: String,
        phase: SchedulePhase,
        extraRepeats: Int,
    ): Boolean = this.runId == runId && slot.phaseId == phase.id && phase.contains(this, extraRepeats)

    private fun resolvedOccurrences(
        decisions: List<Decision>,
        performedOccurrences: Set<OccurrenceKey>,
    ): Set<OccurrenceKey> {
        val latestSessionDecisions =
            decisions
                .filter { it is Decision.MoveSession || it is Decision.SkipSession }
                .groupBy { decision ->
                    when (decision) {
                        is Decision.MoveSession -> decision.occurrence
                        is Decision.SkipSession -> decision.occurrence
                        else -> error("Only session decisions are grouped here")
                    }
                }.mapValues { (_, actions) -> actions.maxWithOrNull(decisionOrder) }
        return performedOccurrences + latestSessionDecisions.filterValues { it is Decision.SkipSession }.keys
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
