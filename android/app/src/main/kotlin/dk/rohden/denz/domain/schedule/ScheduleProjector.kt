package dk.rohden.denz.domain.schedule

import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.TIME_OF_DAY_MINUTES
import java.time.LocalDate
import java.time.ZoneId

enum class SessionStatus {
    DONE,
    MISSED,
    SKIPPED,
    TODAY,
    PLANNED,
}

sealed interface ProjectionEntry {
    val programId: String
    val programName: String
    val date: LocalDate

    data class Session(
        override val programId: String,
        override val programName: String,
        override val date: LocalDate,
        val occurrence: OccurrenceKey,
        val sessionId: String,
        /** Null when unnamed, which the UI shows as "Session N" from [sessionNumber]. */
        val name: String?,
        val timeOfDayMinutes: Int?,
        val status: SessionStatus,
        val position: SessionPosition,
        val planOrder: Int,
        /** The session's place within its day, from 1. */
        val sessionNumber: Int = 1,
    ) : ProjectionEntry

    data class Rest(
        override val programId: String,
        override val programName: String,
        override val date: LocalDate,
        val key: Any,
        val phaseName: String?,
    ) : ProjectionEntry
}

data class Projection(
    val programId: String,
    val programName: String,
    val run: ProgramRun,
    val entries: List<ProjectionEntry>,
    val currentPhaseId: String?,
    val endDate: LocalDate?,
    val isComplete: Boolean,
    val phases: List<ProjectedPhase> = emptyList(),
    /** The day the run begins, which differs from the chosen one when that passed unused or training started early. */
    val startDate: LocalDate = run.startDay,
    /** The last date the walk has settled when the run goes on past the horizon; null when it was walked to its end. */
    val calculatedThrough: LocalDate? = null,
) {
    fun covers(date: LocalDate): Boolean =
        !date.isBefore(startDate) &&
            endDate?.let(date::isAfter) != true &&
            calculatedThrough?.let(date::isAfter) != true

    val sessions: List<ProjectionEntry.Session> get() = entries.filterIsInstance<ProjectionEntry.Session>()

    val pendingMissed: List<ProjectionEntry.Session>
        get() =
            sessions.filter { it.status == SessionStatus.MISSED }.sortedWith(
                compareBy({ it.date }, { it.planOrder }),
            )

    val nextPlannedSession: ProjectionEntry.Session?
        get() = sessions.firstOrNull { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
}

/** Pure calendar-day projection. Dates and wall-clock minutes are never converted through elapsed hours. */
object ScheduleProjector {
    fun project(
        skeleton: ScheduleSkeleton,
        run: ProgramRun,
        today: LocalDate,
        horizon: LocalDate,
        zone: ZoneId,
        decisions: List<Decision> = emptyList(),
        performed: List<Performed> = emptyList(),
    ): Projection {
        require(run.programId == skeleton.programId)
        require(!horizon.isBefore(today))

        val inputs = projectionInputs(skeleton, run.id, today, decisions, performed)
        val walk =
            ScheduleWalk(
                skeleton,
                inputs.visiblePhases,
                run,
                today,
                zone,
                inputs.performedDates,
                inputs.firstPerformedSlotDate,
                inputs.validDecisions,
            )
        val startDate = (inputs.performedDates.values + walk.cursor).min()
        val slots = SequenceWalker.walk(skeleton, inputs.validDecisions, inputs.performedDates.keys)
        val finished = walk.walkTo(horizon, slots)

        val projectedPhases =
            CompletionRule.phases(
                skeleton,
                run.id,
                inputs.validDecisions,
                inputs.performedDates.keys,
                walk.membership.notInRun,
            )
        val hasForever = projectedPhases.any(ProjectedPhase::repeatsForever)
        return Projection(
            programId = skeleton.programId,
            programName = skeleton.programName,
            run = run,
            entries = walk.entries,
            currentPhaseId =
                CurrentPhaseRule.currentPhaseId(
                    visiblePhases = inputs.visiblePhases,
                    entries = walk.entries,
                    today = today,
                    hasPerformed = inputs.performedDates.isNotEmpty(),
                ),
            endDate = walk.cursor.minusDays(1).takeUnless { hasForever || !finished },
            isComplete = CompletionRule.isComplete(projectedPhases),
            phases = projectedPhases,
            startDate = startDate,
            // A run with a forever phase has no end date, also when its walk ran out of slots.
            calculatedThrough = horizon.takeUnless { finished && !hasForever },
        )
    }
}

private data class ProjectionInputs(
    val validDecisions: List<Decision>,
    val visiblePhases: List<SchedulePhase>,
    val performedDates: Map<OccurrenceKey, LocalDate>,
    val firstPerformedSlotDate: LocalDate?,
)

private fun projectionInputs(
    skeleton: ScheduleSkeleton,
    runId: String,
    today: LocalDate,
    decisions: List<Decision>,
    performed: List<Performed>,
): ProjectionInputs {
    val validDecisions = decisions.filter { it.isUsableDecision(today) }
    val skippedPhases = validDecisions.filterIsInstance<Decision.SkipPhase>().mapTo(mutableSetOf()) { it.phaseId }
    val visiblePhases = skeleton.phases.filterNot { it.id in skippedPhases }
    val performedDates =
        performed
            .filter { record ->
                record.programId == skeleton.programId &&
                    record.occurrence?.let { it.runId == runId && it.slot.hasUsableIteration() } == true
            }.mapNotNull { record ->
                val occurrence = record.occurrence ?: return@mapNotNull null
                runCatching { occurrence to record.startedAt.atZone(ZoneId.of(record.zoneId)).toLocalDate() }
                    .getOrNull()
            }.groupBy({ it.first }, { it.second })
            .mapNotNull { (occurrence, dates) -> dates.minOrNull()?.let { occurrence to it } }
            .toMap()
    val firstPerformedSlotDate =
        SequenceWalker
            .walk(skeleton, validDecisions, performedDates.keys)
            .filterIsInstance<ScheduleSlot.Day>()
            .firstOrNull()
            ?.let { day ->
                day.sessions
                    .mapNotNull { session -> performedDates[OccurrenceKey(runId, day.key, session.id)] }
                    .minOrNull()
            }
    return ProjectionInputs(validDecisions, visiblePhases, performedDates, firstPerformedSlotDate)
}

/**
 * Adds [slots] in order and returns false when the run goes on past [horizon]. A thread interrupt stops the walk,
 * and so do forever iterations that keep leaving the cursor where it is, as only the cursor passing the horizon
 * ends a forever phase.
 */
private fun ScheduleWalk.walkTo(
    horizon: LocalDate,
    slots: Sequence<ScheduleSlot>,
): Boolean {
    var stalled = 0
    var iteration: Int? = null
    for (slot in slots) {
        if (Thread.interrupted()) throw InterruptedException()
        if (cursor.isAfter(horizon) || stalled > MAX_STALLED_ITERATIONS) return false
        val before = cursor
        add(slot)
        stalled =
            when {
                cursor != before || slot.phaseId !in foreverPhaseIds -> 0
                slot.iteration != iteration -> stalled + 1
                else -> stalled
            }
        iteration = slot.iteration
    }
    return true
}

/** A day added in a place the run has already passed takes no date. */
private class AddedDays(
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

/** What the run leaves out: the slots the walk passed over and the repeats a replaced phase does not schedule again. */
private class RunMembership(
    private val runId: String,
    private val performedDates: Map<OccurrenceKey, LocalDate>,
    private val addedDays: AddedDays,
) {
    /** These slots do not count against completion. */
    val notInRun = mutableSetOf<SlotKey>()
    private val firstIterations = mutableMapOf<String, Int>()

    /**
     * On first reaching a fixed-length phase whose days were all replaced, the date it continues from; null otherwise.
     * It then continues with the repeat after the last one performed on the deleted days. Records on the new days do
     * not count, so performing one does not move the phase on.
     */
    fun enter(
        phase: SchedulePhase,
        cursor: LocalDate,
    ): LocalDate? {
        if (phase.id in firstIterations) return null
        val since = addedDays.replacedSince(phase, cursor)
        val dayIds = phase.days.mapTo(mutableSetOf()) { it.id }
        firstIterations[phase.id] =
            if (since == null) {
                0
            } else {
                performedDates.keys
                    .filter { it.slot.phaseId == phase.id && it.slot.dayId !in dayIds }
                    .maxOfOrNull { it.slot.iteration + 1 } ?: 0
            }
        return since
    }

    fun isReplacedRepeat(slot: ScheduleSlot.Day): Boolean =
        slot.iteration < firstIterations.getOrDefault(slot.phaseId, 0) && performedIn(slot).isEmpty()

    fun performedIn(slot: ScheduleSlot.Day): List<LocalDate> =
        slot.sessions.mapNotNull { performedDates[OccurrenceKey(runId, slot.key, it.id)] }
}

/** Dates the slots of one run in order, carrying the next free date from slot to slot. */
private class ScheduleWalk(
    private val skeleton: ScheduleSkeleton,
    private val visiblePhases: List<SchedulePhase>,
    private val run: ProgramRun,
    private val today: LocalDate,
    private val zone: ZoneId,
    private val performedDates: Map<OccurrenceKey, LocalDate>,
    firstPerformedSlotDate: LocalDate?,
    decisions: List<Decision>,
) {
    private val phaseNumbers = visiblePhases.withIndex().associate { it.value.id to it.index + 1 }
    private val addedDays = AddedDays(zone, today)
    private val phaseById = skeleton.phases.associateBy { it.id }
    val foreverPhaseIds =
        skeleton.phases
            .filter {
                it.length == PhaseLength.Forever
            }.mapTo(mutableSetOf()) { it.id }
    private val hasPerformed = performedDates.isNotEmpty()
    private val slotMoves =
        decisions
            .filter { it is Decision.MoveDay || it is Decision.StartAhead }
            .groupBy {
                when (it) {
                    is Decision.MoveDay -> it.slot
                    is Decision.StartAhead -> it.targetSlot
                    else -> error("Only slot moves are grouped here")
                }
            }
    private val sessionMoveTargets =
        decisions.filterIsInstance<Decision.MoveSession>().mapTo(mutableSetOf()) { it.occurrence to it.targetDay }
    private val occurrenceDecisions =
        decisions
            .filter { it is Decision.MoveSession || it is Decision.SkipSession }
            .groupBy {
                when (it) {
                    is Decision.MoveSession -> it.occurrence
                    is Decision.SkipSession -> it.occurrence
                    else -> error("Only occurrence decisions are grouped here")
                }
            }.mapValues { (_, actions) -> actions.maxWithOrNull(decisionOrder) }
    private var nextSessionOrder = 0

    /** The day after the last performed or still open session walked so far: a performed slot pulls no further back. */
    private var floor = LocalDate.MIN

    val entries = mutableListOf<ProjectionEntry>()

    val membership = RunMembership(run.id, performedDates, addedDays)
    var cursor: LocalDate = firstPerformedSlotDate ?: if (hasPerformed || run.startDay >= today) run.startDay else today
        private set

    fun add(slot: ScheduleSlot) {
        when (slot) {
            is ScheduleSlot.Resume -> {
                cursor = maxOf(cursor, slot.decidedDay)
                floor = maxOf(floor, slot.decidedDay)
            }

            is ScheduleSlot.Day -> {
                if (slot.phaseId !in foreverPhaseIds) {
                    cursor = membership.enter(phaseById.getValue(slot.phaseId), cursor) ?: cursor
                }
                when {
                    membership.isReplacedRepeat(slot) -> membership.notInRun += slot.key
                    slot.passedOver && isSkipped(slot) -> addPassedOver(slot)
                    else -> addDay(slot)
                }
            }

            is ScheduleSlot.Gap -> {
                if (!slot.passedOver) addGap(slot)
            }
        }
    }

    /** True for a rest day too, which has nothing left to do. */
    private fun isSkipped(slot: ScheduleSlot.Day): Boolean =
        slot.sessions.all { session ->
            val occurrence = OccurrenceKey(run.id, slot.key, session.id)
            occurrence !in performedDates && occurrenceDecisions[occurrence] is Decision.SkipSession
        }

    /** Shows the skipped sessions on the dates they had without moving the cursor. */
    private fun addPassedOver(slot: ScheduleSlot.Day) {
        if (addedDays.isAfter(slot.day, cursor)) {
            membership.notInRun += slot.key
        } else {
            addSessions(slot, cursor, position(slot))
        }
    }

    private fun addDay(slot: ScheduleSlot.Day) {
        if (slot.phaseId in foreverPhaseIds) {
            addedDays.replacedSince(phaseById.getValue(slot.phaseId), cursor)?.let { cursor = it }
        }
        val performedInSlot = membership.performedIn(slot)
        if (performedInSlot.isEmpty() && addedDays.isAfter(slot.day, cursor)) {
            membership.notInRun += slot.key
            return
        }
        val movedDay =
            slotMoves[slot.key]
                .orEmpty()
                .filterNot { it is Decision.MoveDay && isOverruledBySkips(it, slot) }
                .maxWithOrNull(decisionOrder)
                .targetDay()
        val date = performedInSlot.minOrNull() ?: movedDay?.let { maxOf(cursor, it) } ?: cursor
        val performed = performedInSlot.isNotEmpty()
        if (performed) pullBack(maxOf(floor, date))
        val position = position(slot)
        if (slot.day.rest || slot.day.sessions.isEmpty()) addRest(date, slot.key, position.phaseName)
        val nextDay = addSessions(slot, date, position).plusDays(1)
        // The schedule follows from the day a slot was performed, also when that is before the day it was planned.
        cursor = if (performed) maxOf(floor, nextDay) else nextDay
    }

    /** Drops the rest and gap days that a session performed early has taken the place of. */
    private fun pullBack(day: LocalDate) {
        if (!day.isBefore(cursor)) return
        entries.removeAll { it is ProjectionEntry.Rest && !it.date.isBefore(day) }
    }

    private fun position(slot: ScheduleSlot.Day): SessionPosition {
        val phase = phaseById.getValue(slot.phaseId)
        return SessionPosition(
            programName = skeleton.programName,
            phaseId = phase.id,
            phaseName = phaseName(phase),
            phaseNumber = phaseNumbers.getValue(phase.id),
            phaseCount = visiblePhases.size,
            iteration = slot.iteration,
            dayNumber = slot.dayNumber,
            dayCount = slot.dayCount,
        )
    }

    /** Adds the slot's sessions and returns the last day the slot takes up. */
    private fun addSessions(
        slot: ScheduleSlot.Day,
        date: LocalDate,
        position: SessionPosition,
    ): LocalDate {
        var lastSessionDay = date
        slot.day.sessions.forEachIndexed { sessionIndex, session ->
            if (session.id in slot.dropped) return@forEachIndexed
            val occurrence = OccurrenceKey(run.id, slot.key, session.id)
            val actualDay = performedDates[occurrence]
            val occurrenceDecision = occurrenceDecisions[occurrence]
            val skip = occurrenceDecision as? Decision.SkipSession
            val sessionDay =
                actualDay
                    ?: skip?.targetDay
                    ?: (occurrenceDecision as? Decision.MoveSession)?.targetDay?.let { maxOf(date, it) }
                    ?: date
            // A skipped date is display only, unless the session was skipped on the date a push had moved it to.
            val holdsLaterSlots = actualDay != null || skip == null || (occurrence to sessionDay) in sessionMoveTargets
            if (holdsLaterSlots && sessionDay.isAfter(lastSessionDay)) lastSessionDay = sessionDay
            if (skip == null || actualDay != null) floor = maxOf(floor, sessionDay.plusDays(1))
            entries +=
                ProjectionEntry.Session(
                    programId = skeleton.programId,
                    programName = skeleton.programName,
                    date = sessionDay,
                    occurrence = occurrence,
                    sessionId = session.id,
                    name = session.name?.takeIf(String::isNotBlank),
                    sessionNumber = sessionIndex + 1,
                    timeOfDayMinutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES },
                    status =
                        status(
                            sessionDay,
                            today,
                            hasPerformed,
                            performed = actualDay != null,
                            skipped = occurrenceDecision is Decision.SkipSession,
                        ),
                    position = position,
                    planOrder = nextSessionOrder++,
                )
        }
        return lastSessionDay
    }

    /**
     * A whole-day push loses to later skips of every session of the day made without seeing it, which show an
     * earlier date than the push moved the day to.
     */
    private fun isOverruledBySkips(
        move: Decision.MoveDay,
        slot: ScheduleSlot.Day,
    ): Boolean =
        slot.sessions.isNotEmpty() &&
            slot.sessions.all { session ->
                val skip = occurrenceDecisions[OccurrenceKey(run.id, slot.key, session.id)] as? Decision.SkipSession
                skip?.targetDay?.isBefore(move.targetDay) == true && decisionOrder.compare(skip, move) > 0
            }

    private fun addGap(slot: ScheduleSlot.Gap) {
        addRest(cursor, slot.key, phaseById[slot.phaseId]?.let(::phaseName))
        cursor = cursor.plusDays(1)
    }

    private fun addRest(
        date: LocalDate,
        key: Any,
        phaseName: String?,
    ) {
        entries += ProjectionEntry.Rest(skeleton.programId, skeleton.programName, date, key, phaseName)
    }

    private fun phaseName(phase: SchedulePhase): String? = phase.name?.takeIf(String::isNotBlank)
}

private fun status(
    date: LocalDate,
    today: LocalDate,
    hasPerformed: Boolean,
    performed: Boolean,
    skipped: Boolean,
): SessionStatus =
    when {
        performed -> SessionStatus.DONE
        skipped -> SessionStatus.SKIPPED
        date.isBefore(today) && hasPerformed -> SessionStatus.MISSED
        date == today -> SessionStatus.TODAY
        else -> SessionStatus.PLANNED
    }

private fun Decision?.targetDay(): LocalDate? =
    when (this) {
        is Decision.MoveDay -> targetDay
        is Decision.StartAhead -> targetDay
        else -> null
    }

private fun Decision.isUsableDecision(today: LocalDate): Boolean =
    decidedDay.isUsableDecisionDay(today) &&
        when (this) {
            is Decision.MoveDay -> {
                slot.hasUsableIteration() && targetDay.isUsableDecisionDay(today)
            }

            is Decision.MoveSession -> {
                occurrence.slot.hasUsableIteration() && targetDay.isUsableDecisionDay(today)
            }

            is Decision.SkipSession -> {
                occurrence.slot.hasUsableIteration() && targetDay?.isUsableDecisionDay(today) != false
            }

            is Decision.EndPhase -> {
                firstDroppedSlot.hasUsableIteration()
            }

            is Decision.StartAhead -> {
                targetSlot.hasUsableIteration() && beforeSlot.hasUsableIteration() &&
                    targetDay.isUsableDecisionDay(today)
            }

            else -> {
                true
            }
        }

private fun SlotKey.hasUsableIteration(): Boolean = iteration in 0..MAX_SCHEDULE_ITERATION_INDEX

private fun LocalDate.isUsableDecisionDay(today: LocalDate): Boolean =
    toEpochDay() in MIN_DECISION_EPOCH_DAY..MAX_DECISION_EPOCH_DAY &&
        !isBefore(today.minusYears(MAX_DECISION_YEARS)) &&
        !isAfter(today.plusYears(MAX_DECISION_YEARS))

private const val MAX_STALLED_ITERATIONS = 10_000
private const val MIN_DECISION_EPOCH_DAY = 0L
private const val MAX_DECISION_EPOCH_DAY = 2_932_896L
private const val MAX_DECISION_YEARS = 10L
