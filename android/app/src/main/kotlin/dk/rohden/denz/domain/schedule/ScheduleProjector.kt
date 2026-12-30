package dk.rohden.denz.domain.schedule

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
        val name: String,
        val timeOfDayMinutes: Int?,
        val status: SessionStatus,
        val position: SessionPosition,
        val planOrder: Int,
    ) : ProjectionEntry

    data class Rest(
        override val programId: String,
        override val programName: String,
        override val date: LocalDate,
        val key: Any,
        val phaseName: String,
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
) {
    fun covers(date: LocalDate): Boolean = !date.isBefore(startDate) && endDate?.let(date::isAfter) != true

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
        val startDate = walk.cursor
        var finished = true

        for (slot in SequenceWalker.walk(skeleton, inputs.validDecisions)) {
            if (walk.cursor.isAfter(horizon)) {
                finished = false
                break
            }
            walk.add(slot)
        }

        val hasForever = inputs.projectedPhases.any(ProjectedPhase::repeatsForever)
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
            isComplete = CompletionRule.isComplete(inputs.projectedPhases),
            phases = inputs.projectedPhases,
            startDate = startDate,
        )
    }
}

private data class ProjectionInputs(
    val validDecisions: List<Decision>,
    val visiblePhases: List<SchedulePhase>,
    val performedDates: Map<OccurrenceKey, LocalDate>,
    val firstPerformedSlotDate: LocalDate?,
    val projectedPhases: List<ProjectedPhase>,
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
            .walk(skeleton, validDecisions)
            .filterIsInstance<ScheduleSlot.Day>()
            .firstOrNull()
            ?.let { day ->
                day.day.sessions
                    .mapNotNull { session -> performedDates[OccurrenceKey(runId, day.key, session.id)] }
                    .minOrNull()
            }
    val projectedPhases = CompletionRule.phases(skeleton, runId, validDecisions, performedDates.keys)
    return ProjectionInputs(validDecisions, visiblePhases, performedDates, firstPerformedSlotDate, projectedPhases)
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
    private val phaseById = skeleton.phases.associateBy { it.id }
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
            }.mapValues { (_, moves) -> moves.maxWithOrNull(decisionOrder) }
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

    val entries = mutableListOf<ProjectionEntry>()
    var cursor: LocalDate = firstPerformedSlotDate ?: if (hasPerformed || run.startDay >= today) run.startDay else today
        private set

    fun add(slot: ScheduleSlot) {
        when (slot) {
            is ScheduleSlot.Resume -> cursor = maxOf(cursor, slot.decidedDay)
            is ScheduleSlot.Day -> addDay(slot)
            is ScheduleSlot.Gap -> addGap(slot)
        }
    }

    private fun addDay(slot: ScheduleSlot.Day) {
        val createdDay =
            runCatching {
                slot.day.createdAt
                    .atZone(zone)
                    .toLocalDate()
            }.getOrNull() ?: return
        if (createdDay.isAfter(cursor)) return
        val performedInSlot =
            slot.day.sessions
                .mapNotNull { session -> performedDates[OccurrenceKey(run.id, slot.key, session.id)] }
        val movedDay = slotMoves[slot.key].targetDay()
        val date = performedInSlot.minOrNull() ?: movedDay?.let { maxOf(cursor, it) } ?: cursor
        val phase = phaseById.getValue(slot.phaseId)
        val position =
            SessionPosition(
                programName = skeleton.programName,
                phaseId = phase.id,
                phaseName = phaseName(phase),
                phaseNumber = phaseNumbers.getValue(phase.id),
                phaseCount = visiblePhases.size,
                iteration = slot.iteration,
                dayNumber = slot.dayNumber,
                dayCount = slot.dayCount,
            )
        if (slot.day.rest || slot.day.sessions.isEmpty()) addRest(date, slot.key, position.phaseName)
        var lastSessionDay = maxOf(cursor, date)
        slot.day.sessions.forEachIndexed { sessionIndex, session ->
            val occurrence = OccurrenceKey(run.id, slot.key, session.id)
            val actualDay = performedDates[occurrence]
            val occurrenceDecision = occurrenceDecisions[occurrence]
            val sessionDay =
                actualDay
                    ?: (occurrenceDecision as? Decision.MoveSession)?.targetDay?.let { maxOf(date, it) } ?: date
            if (sessionDay.isAfter(lastSessionDay)) lastSessionDay = sessionDay
            entries +=
                ProjectionEntry.Session(
                    programId = skeleton.programId,
                    programName = skeleton.programName,
                    date = sessionDay,
                    occurrence = occurrence,
                    sessionId = session.id,
                    name = session.name?.takeIf(String::isNotBlank) ?: "Session ${sessionIndex + 1}",
                    timeOfDayMinutes = session.timeOfDayMinutes?.takeIf { it in TIME_OF_DAY_MINUTES },
                    status =
                        status(
                            sessionDay,
                            performed = actualDay != null,
                            skipped = occurrenceDecision is Decision.SkipSession,
                        ),
                    position = position,
                    planOrder = nextSessionOrder++,
                )
        }
        cursor = lastSessionDay.plusDays(1)
    }

    private fun status(
        date: LocalDate,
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

    private fun addGap(slot: ScheduleSlot.Gap) {
        addRest(cursor, slot.key, phaseById[slot.phaseId]?.let(::phaseName).orEmpty())
        cursor = cursor.plusDays(1)
    }

    private fun Decision?.targetDay(): LocalDate? =
        when (this) {
            is Decision.MoveDay -> targetDay
            is Decision.StartAhead -> targetDay
            else -> null
        }

    private fun addRest(
        date: LocalDate,
        key: Any,
        phaseName: String,
    ) {
        entries += ProjectionEntry.Rest(skeleton.programId, skeleton.programName, date, key, phaseName)
    }

    private fun phaseName(phase: SchedulePhase): String =
        phase.name?.takeIf(String::isNotBlank) ?: "Phase ${phaseNumbers[phase.id] ?: 1}"
}

private val decisionOrder = compareBy<Decision>(Decision::createdAt, Decision::id)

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
                occurrence.slot.hasUsableIteration()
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

private const val MIN_DECISION_EPOCH_DAY = 0L
private const val MAX_DECISION_EPOCH_DAY = 2_932_896L
private const val MAX_DECISION_YEARS = 10L
