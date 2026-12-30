package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import java.time.LocalDate

sealed interface ScheduleSlot {
    val phaseId: String
    val iteration: Int

    data class Resume(
        override val phaseId: String,
        override val iteration: Int,
        val decidedDay: LocalDate,
    ) : ScheduleSlot

    data class Day(
        override val phaseId: String,
        override val iteration: Int,
        val day: ScheduleDay,
        val dayNumber: Int,
        val dayCount: Int,
        /** Started ahead of with "Skip them": once skipped, the slot takes no calendar day. */
        val passedOver: Boolean = false,
        /** Sessions of the day that an ended phase no longer holds. */
        val dropped: Set<String> = emptySet(),
    ) : ScheduleSlot {
        val key = SlotKey(phaseId, iteration, day.id)
        val sessions get() = day.sessions.filterNot { it.id in dropped }
    }

    data class Gap(
        override val phaseId: String,
        override val iteration: Int,
        val index: Int,
        val passedOver: Boolean = false,
    ) : ScheduleSlot {
        val key = GapKey(phaseId, iteration, index)
    }
}

/** Lazily expands ordered phases into their planned day and gap slots. */
object SequenceWalker {
    fun walk(
        skeleton: ScheduleSkeleton,
        decisions: List<Decision> = emptyList(),
        /** Performed occurrences of the run, which an ended phase keeps also when its first dropped day is gone. */
        performed: Set<OccurrenceKey> = emptySet(),
    ): Sequence<ScheduleSlot> {
        val ordered = decisions.sortedWith(compareBy(Decision::createdAt, Decision::id))
        val operations = skeleton.phaseOperations(ordered, performed)
        val aheadSlots =
            ordered
                .filterIsInstance<Decision.StartAhead>()
                .groupBy(Decision.StartAhead::targetSlot)
                .values
                .mapNotNull { moves ->
                    val decision =
                        moves.maxWithOrNull(compareBy(Decision.StartAhead::createdAt, Decision.StartAhead::id))
                            ?: return@mapNotNull null
                    val target = skeleton.daySlot(decision.targetSlot, operations) ?: return@mapNotNull null
                    val before = skeleton.daySlot(decision.beforeSlot, operations) ?: return@mapNotNull null
                    if (target.key == before.key) return@mapNotNull null
                    StartAheadSlot(target, before.key, decision, skeleton.restDaysAfter(target.key, operations))
                }
        return reordered(skeleton.baseWalk(operations), aheadSlots, ordered)
    }

    /**
     * Places each started-ahead day, with the rest days that follow it, before the slot it was started ahead of. The
     * slots it passed keep their order. "Skip them" writes its skips together with the start, at the same instant.
     */
    private fun reordered(
        slots: Sequence<ScheduleSlot>,
        aheadSlots: List<StartAheadSlot>,
        decisions: List<Decision>,
    ): Sequence<ScheduleSlot> {
        val skippedAt = decisions.filterIsInstance<Decision.SkipSession>().mapTo(mutableSetOf()) { it.createdAt }
        val movedKeys = aheadSlots.flatMapTo(mutableSetOf()) { move -> move.block.map(ScheduleSlot.Day::key) }
        val targetKeys = aheadSlots.mapTo(mutableSetOf()) { it.target.key }
        val movesBefore =
            aheadSlots
                .groupBy(StartAheadSlot::before)
                .mapValues { (_, moves) -> moves.sortedWith(compareBy({ it.decision.createdAt }, { it.decision.id })) }
        val skipping = aheadSlots.filter { it.decision.createdAt in skippedAt }

        return sequence {
            val passed = mutableSetOf<SlotKey>()
            val open = mutableSetOf<SlotKey>()
            for (slot in slots) {
                if (slot is ScheduleSlot.Day) {
                    movesBefore[slot.key].orEmpty().forEach { yieldAll(it.block) }
                    skipping.forEach { move ->
                        if (move.before == slot.key && move.target.key !in passed) open += move.target.key
                    }
                    // Only the targets are looked up, so a schedule without end does not collect every slot.
                    if (slot.key in targetKeys) passed += slot.key
                    open -= slot.key
                    if (slot.key !in movedKeys) yield(slot.copy(passedOver = open.isNotEmpty()))
                } else if (slot is ScheduleSlot.Gap) {
                    yield(slot.copy(passedOver = open.isNotEmpty()))
                } else {
                    yield(slot)
                }
            }
        }
    }

    private fun ScheduleSkeleton.restDaysAfter(
        key: SlotKey,
        operations: PhaseOperations,
    ): List<ScheduleSlot.Day> {
        val days = phases.first { it.id == key.phaseId }.days
        return days
            .drop(days.indexOfFirst { it.id == key.dayId } + 1)
            .takeWhile { it.sessions.isEmpty() }
            .mapNotNull { daySlot(SlotKey(key.phaseId, key.iteration, it.id), operations) }
    }

    private fun ScheduleSkeleton.baseWalk(operations: PhaseOperations): Sequence<ScheduleSlot> =
        sequence {
            phases.forEach { phase -> yieldAll(phase.walkSlots(operations)) }
        }

    private fun SchedulePhase.walkSlots(operations: PhaseOperations): Sequence<ScheduleSlot> =
        sequence {
            val skip = operations.skipped[id]
            if (skip != null) {
                yield(ScheduleSlot.Resume(id, 0, skip.decidedDay))
                return@sequence
            }
            val end = operations.ended[id]
            val iterations = iterationCount(operations.extraRepeats[id].orZero()) ?: Int.MAX_VALUE
            // Devices can each delete another day. Iterating such a phase would yield nothing, without end if forever.
            if (days.isEmpty()) {
                yieldAll(dayLessSlots(end, iterations))
                return@sequence
            }
            for (iteration in 0 until iterations) {
                if (end != null && iteration == end.iteration) {
                    days.forEachIndexed { index, day ->
                        if (end.keeps(day.id)) {
                            val dropped = end.dropped(day)
                            yield(ScheduleSlot.Day(id, iteration, day, index + 1, days.size, dropped = dropped))
                        }
                    }
                    yield(ScheduleSlot.Resume(id, iteration, end.decidedDay))
                    yieldAll(gapSlots(iteration))
                    break
                }
                days.forEachIndexed { index, day ->
                    yield(ScheduleSlot.Day(id, iteration, day, index + 1, days.size))
                }
                if (length != PhaseLength.Forever && iteration == iterations - 1) {
                    gapSlots(iteration).forEach { yield(it) }
                }
            }
        }

    /** All that is left of a phase without days: where an ended one resumes, and the gap after it. */
    private fun SchedulePhase.dayLessSlots(
        end: EndCutoff?,
        iterations: Int,
    ): Sequence<ScheduleSlot> =
        sequence {
            if (end != null) {
                yield(ScheduleSlot.Resume(id, end.iteration, end.decidedDay))
                yieldAll(gapSlots(end.iteration))
            } else if (length != PhaseLength.Forever) {
                yieldAll(gapSlots(iterations - 1))
            }
        }

    private fun SchedulePhase.gapSlots(iteration: Int): Sequence<ScheduleSlot.Gap> =
        (0 until gapDays.coerceIn(0, MAX_GAP_DAYS)).asSequence().map { index ->
            ScheduleSlot.Gap(id, iteration, index)
        }

    private fun ScheduleSkeleton.daySlot(
        key: SlotKey,
        operations: PhaseOperations,
    ): ScheduleSlot.Day? =
        phases
            .firstOrNull { it.id == key.phaseId }
            ?.takeIf { it.id !in operations.skipped }
            ?.let { phase ->
                val dayIndex = phase.days.indexOfFirst { it.id == key.dayId }
                val iterations = phase.iterationCount(operations.extraRepeats[phase.id].orZero()) ?: Int.MAX_VALUE
                val end = operations.ended[phase.id]
                if (dayIndex < 0 || key.iteration !in 0 until iterations || end?.holds(key) == false) {
                    null
                } else {
                    val day = phase.days[dayIndex]
                    val dropped = end?.takeIf { it.iteration == key.iteration }?.dropped(day).orEmpty()
                    ScheduleSlot.Day(phase.id, key.iteration, day, dayIndex + 1, phase.days.size, dropped = dropped)
                }
            }

    internal fun ScheduleSkeleton.phaseOperations(
        decisions: List<Decision>,
        performed: Set<OccurrenceKey> = emptySet(),
    ): PhaseOperations {
        val latestSkips =
            decisions
                .filterIsInstance<Decision.SkipPhase>()
                .filter { decision -> phases.any { it.id == decision.phaseId } }
                .groupBy(Decision.SkipPhase::phaseId)
                .mapNotNull { (phaseId, values) -> values.maxWithOrNull(decisionOrder)?.let { phaseId to it } }
                .toMap()
        val repeats =
            decisions
                .filterIsInstance<Decision.RepeatPhase>()
                .filter { decision -> phases.any { it.id == decision.phaseId } }
                .groupingBy(Decision.RepeatPhase::phaseId)
                .eachCount()
                .mapValues { (_, count) -> count.coerceAtMost(MAX_REPEATS) }
        val resolved = resolvedOccurrences(decisions, performed)
        val latestEnds =
            decisions
                .filterIsInstance<Decision.EndPhase>()
                .filter { it.firstDroppedSlot.phaseId !in latestSkips }
                .filter { decision ->
                    val phase = phases.firstOrNull { it.id == decision.firstDroppedSlot.phaseId } ?: return@filter false
                    val iterations = phase.iterationCount(repeats[phase.id].orZero())
                    decision.firstDroppedSlot.iteration >= 0 &&
                        (iterations == null || decision.firstDroppedSlot.iteration < iterations)
                }.groupBy { it.firstDroppedSlot.phaseId }
                .mapNotNull { (phaseId, values) ->
                    val end = values.maxWithOrNull(decisionOrder) ?: return@mapNotNull null
                    phaseId to EndCutoff(phases.first { it.id == phaseId }, end, resolved)
                }.toMap()
        return PhaseOperations(latestSkips, repeats, latestEnds)
    }

    internal data class PhaseOperations(
        val skipped: Map<String, Decision.SkipPhase>,
        val extraRepeats: Map<String, Int>,
        val ended: Map<String, EndCutoff>,
    )

    private data class StartAheadSlot(
        val target: ScheduleSlot.Day,
        val before: SlotKey,
        val decision: Decision.StartAhead,
        val restAfter: List<ScheduleSlot.Day>,
    ) {
        val block = listOf(target) + restAfter
    }

    private fun Int?.orZero() = this ?: 0

    private const val MAX_GAP_DAYS = 90
}

/**
 * What an ended phase still holds of the iteration it was ended in: the days before the first dropped one.
 * When that day was deleted, only the sessions already performed or skipped, with the rest days between them.
 */
internal class EndCutoff(
    phase: SchedulePhase,
    end: Decision.EndPhase,
    resolved: Set<OccurrenceKey>,
) {
    val iteration = end.firstDroppedSlot.iteration
    val decidedDay = end.decidedDay
    val decidedAt = end.createdAt

    /** Day id to the ids of the sessions kept of it. */
    private val kept: Map<String, Set<String>> = keptDays(phase, end.firstDroppedSlot.dayId, resolved)

    fun keeps(dayId: String): Boolean = dayId in kept

    fun sessions(day: ScheduleDay): List<ScheduleSession> = day.sessions.filter { it.id in kept[day.id].orEmpty() }

    fun dropped(day: ScheduleDay): Set<String> = day.sessions.mapTo(mutableSetOf()) { it.id } - kept[day.id].orEmpty()

    fun holds(slot: SlotKey): Boolean = slot.iteration < iteration || (slot.iteration == iteration && keeps(slot.dayId))

    private fun keptDays(
        phase: SchedulePhase,
        firstDroppedDayId: String,
        resolved: Set<OccurrenceKey>,
    ): Map<String, Set<String>> {
        val cutoff = phase.days.indexOfFirst { it.id == firstDroppedDayId }
        if (cutoff >= 0) {
            return phase.days.take(cutoff).associate { day -> day.id to day.sessions.map { it.id }.toSet() }
        }
        val done =
            resolved
                .filter { it.slot.phaseId == phase.id && it.slot.iteration == iteration }
                .groupBy({ it.slot.dayId }, { it.sessionId })
        val days =
            phase.days.map { day ->
                day to
                    day.sessions
                        .map { it.id }
                        .filter { it in done[day.id].orEmpty() }
                        .toSet()
            }
        return days
            .take(days.indexOfLast { it.second.isNotEmpty() } + 1)
            .filter { (day, sessions) -> day.sessions.isEmpty() || sessions.isNotEmpty() }
            .associate { (day, sessions) -> day.id to sessions }
    }
}

/** The occurrences that were performed, or whose latest session decision is a skip. */
internal fun resolvedOccurrences(
    decisions: List<Decision>,
    performed: Set<OccurrenceKey>,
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
    return performed + latestSessionDecisions.filterValues { it is Decision.SkipSession }.keys
}

internal fun SchedulePhase.iterationCount(extraRepeats: Int): Int? =
    when (val length = length) {
        PhaseLength.Once -> 1
        is PhaseLength.Repeat -> (length.count ?: 1).coerceIn(1, MAX_REPEATS)
        PhaseLength.Forever -> null
        is PhaseLength.Unknown -> 1
    }?.let { (it + extraRepeats).coerceAtMost(MAX_REPEATS) }

private const val MAX_REPEATS = 10_000

internal const val MAX_SCHEDULE_ITERATION_INDEX = 9_999
