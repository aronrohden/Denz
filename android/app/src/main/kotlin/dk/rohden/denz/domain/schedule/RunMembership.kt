package dk.rohden.denz.domain.schedule

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.BitSet

/**
 * The slots that are not part of the run. A replaced plan can leave out every day of every repeat, so the iterations
 * are kept as bits per day rather than as a key each.
 */
class SlotsNotInRun {
    private val days = mutableMapOf<Pair<String, String>, BitSet>()

    fun add(slot: SlotKey) {
        days.getOrPut(slot.phaseId to slot.dayId, ::BitSet).set(slot.iteration)
    }

    operator fun contains(slot: SlotKey): Boolean = days[slot.phaseId to slot.dayId]?.get(slot.iteration) == true

    /** How many of the day's iterations before [end] are left out. */
    fun countBefore(
        phaseId: String,
        dayId: String,
        end: Int,
    ): Int = days[phaseId to dayId]?.get(0, end)?.cardinality() ?: 0
}

/** A day added in a place the run has already passed takes no date. */
internal class AddedDays(
    private val zone: ZoneId,
    private val today: LocalDate,
) {
    fun isAfter(
        day: ScheduleDay,
        cursor: LocalDate,
    ): Boolean = addedOn(day)?.isAfter(cursor) != false

    /**
     * When every day of a phase was added after the cursor, passing them over would lose all its repeats, or go on
     * without end for a forever phase, so the phase continues from the first day that was added. Null otherwise.
     */
    fun replacedSince(
        phase: SchedulePhase,
        cursor: LocalDate,
    ): LocalDate? =
        if (phase.days.all { isAfter(it, cursor) }) {
            phase.days.mapNotNull(::addedOn).minOrNull()
        } else {
            null
        }

    /** Never after today: nothing from today on has been passed, also when this device's clock runs behind. */
    private fun addedOn(day: ScheduleDay): LocalDate? =
        runCatching { minOf(day.createdAt.atZone(zone).toLocalDate(), today) }.getOrNull()
}

/** When a session was performed or skipped, and the date it is shown on. */
internal data class Resolution(
    val at: Instant,
    val date: LocalDate,
)

/** What the run leaves out: the slots the walk passed over and the repeats a replaced phase does not schedule again. */
internal class RunMembership(
    private val skeleton: ScheduleSkeleton,
    private val runId: String,
    private val performedDates: Map<OccurrenceKey, LocalDate>,
    performedAt: Map<OccurrenceKey, Instant>,
    decisions: Collection<Decision?>,
    private val operations: SequenceWalker.PhaseOperations,
    private val addedDays: AddedDays,
) {
    /** These slots do not count against completion. */
    val notInRun = SlotsNotInRun()
    private val firstIterations = mutableMapOf<String, Int>()
    private val resolutions: Map<OccurrenceKey, Resolution> =
        decisions
            .filterIsInstance<Decision.SkipSession>()
            .associate { it.occurrence to Resolution(it.createdAt, it.targetDay ?: it.decidedDay) } +
            performedDates.mapValues { (occurrence, date) -> Resolution(performedAt.getValue(occurrence), date) }

    fun leaveOut(slot: ScheduleSlot.Day) {
        if (slot.sessions.isNotEmpty()) notInRun.add(slot.key)
    }

    /**
     * Returns the date the walk continues from on reaching a fixed-length phase. When all its days were replaced, and
     * not only after it was ended, it continues from the day they were added, with the repeat after the last one
     * performed on the deleted days, or with its last repeat when none is left. Records on the new days do not count
     * towards this, so performing one does not move the phase on. A finished phase instead continues after what was
     * performed on the deleted days.
     */
    fun enter(
        phase: SchedulePhase,
        cursor: LocalDate,
    ): LocalDate {
        if (phase.id in firstIterations || isReplacedAfterEnd(phase)) return cursor
        firstIterations[phase.id] = 0
        return addedDays.replacedSince(phase, cursor)?.let { continueReplaced(phase, cursor, it) } ?: cursor
    }

    private fun continueReplaced(
        phase: SchedulePhase,
        cursor: LocalDate,
        since: LocalDate,
    ): LocalDate {
        val iterations = checkNotNull(phase.iterationCount(operations.extraRepeats[phase.id] ?: 0))
        val performed = removedDayResolutions(phase).filterKeys { it in performedDates }
        val next = performed.keys.maxOfOrNull { it.slot.iteration + 1 } ?: 0
        // A later phase started after the replacement changes nothing, so the new sessions cannot vanish.
        val finished = next >= iterations && laterPhaseStarted(phase)
        firstIterations[phase.id] = if (finished) iterations else minOf(next, iterations - 1)
        val afterPerformed = performed.values.maxOfOrNull { it.date.plusDays(1) } ?: cursor
        return if (finished) maxOf(cursor, afterPerformed) else since
    }

    /**
     * Where the walk stands on leaving an ended phase whose days were all replaced since: each slot done on the
     * deleted days takes its day again, so that the later phases do not move.
     */
    fun resume(
        phaseId: String,
        cursor: LocalDate,
    ): LocalDate {
        val phase = skeleton.phases.first { it.id == phaseId }
        if (!isReplacedAfterEnd(phase)) return cursor
        return removedDayResolutions(phase)
            .entries
            .groupBy { it.key.slot }
            .entries
            .sortedWith(compareBy({ it.key.iteration }, { slot -> slot.value.minOf { it.value.date } }))
            .fold(cursor) { day, (_, sessions) ->
                val performed = sessions.filter { it.key in performedDates }
                performed.minOfOrNull { it.value.date }?.plusDays(1) ?: day.plusDays(1)
            }
    }

    fun isReplacedAfterEnd(phase: SchedulePhase): Boolean =
        operations.ended[phase.id]?.let { end -> phase.days.all { it.createdAt > end.decidedAt } } == true

    fun isReplacedRepeat(slot: ScheduleSlot.Day): Boolean {
        val replaced =
            slot.iteration < firstIterations.getOrDefault(slot.phaseId, 0) ||
                isReplacedAfterEnd(skeleton.phases.first { it.id == slot.phaseId })
        return replaced && performedIn(slot).isEmpty()
    }

    fun performedIn(slot: ScheduleSlot.Day): List<LocalDate> =
        slot.sessions.mapNotNull { performedDates[OccurrenceKey(runId, slot.key, it.id)] }

    private fun laterPhaseStarted(phase: SchedulePhase): Boolean {
        val replacedAt = phase.days.minOfOrNull { it.createdAt } ?: return false
        val later =
            skeleton.phases
                .dropWhile { it.id != phase.id }
                .drop(1)
                .mapTo(mutableSetOf()) { it.id }
        return resolutions.any { (occurrence, resolution) ->
            occurrence.runId == runId && occurrence.slot.phaseId in later && resolution.at < replacedAt
        }
    }

    private fun removedDayResolutions(phase: SchedulePhase): Map<OccurrenceKey, Resolution> {
        val dayIds = phase.days.mapTo(mutableSetOf()) { it.id }
        return resolutions.filterKeys {
            it.runId == runId && it.slot.phaseId == phase.id && it.slot.dayId !in dayIds
        }
    }
}
