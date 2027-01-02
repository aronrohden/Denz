package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.nameWith
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.program.DurationEstimate
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.domain.workout.ActiveWorkoutSnapshot
import dk.rohden.denz.domain.workout.ExerciseStatus
import dk.rohden.denz.domain.workout.SnapshotExercise
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.DayOrdered
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.schedule.ui.scheduleDayOrder
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@Immutable
data class ActiveExercise(
    /** Null when the exercise is gone. */
    val name: String?,
    /** The number of the current working set; null during a warm-up. */
    val setNumber: Int?,
    val workingSets: Int,
)

/** The live workout as its card on Home shows it. */
@Immutable
data class ActiveWorkoutModel(
    val workoutId: String,
    val name: String,
    val startedAt: Instant,
    /** Empty when the workout has no exercises. */
    val statuses: List<ExerciseStatus>,
    /** Null when nothing is pending. */
    val exercise: ActiveExercise?,
    /** Null while nobody rests. */
    val rest: RestTimer? = null,
)

/** The sessions that get a card: those of today in their order, and the next one after today. */
internal data class CardSessions(
    val today: List<ProjectionEntry.Session>,
    val nextUp: ProjectionEntry.Session?,
) {
    val all: List<ProjectionEntry.Session> get() = today + listOfNotNull(nextUp)
}

private class Ordered(
    val session: ProjectionEntry.Session,
    projection: Projection,
) : DayOrdered {
    override val timeOfDayMinutes = session.timeOfDayMinutes
    override val programStartDay: LocalDate = projection.run.startDay
    override val programName = session.programName
    override val planOrder = session.planOrder
}

/** The exercises that have been read, and the ids that were asked for. */
internal data class ReadExercises(
    val ids: Set<String> = emptySet(),
    val byId: Map<String, Exercise> = emptyMap(),
)

private const val MINUTES_PER_HOUR = 60

internal object HomeMapper {
    /** [liveWorkoutId] is the workout that has the active card, whose session gets no other. */
    fun cardSessions(
        snapshot: ScheduleSnapshot,
        performed: List<Performed>,
        liveWorkoutId: String?,
    ): CardSessions {
        val today = snapshot.today.date
        val live = performed.filter { it.logId == liveWorkoutId }.mapNotNullTo(mutableSetOf()) { it.occurrence }
        val ordered =
            snapshot.projections.flatMap { projection -> projection.sessions.map { Ordered(it, projection) } }
        return CardSessions(
            today =
                ordered
                    .filter { it.session.date == today && it.session.occurrence !in live }
                    .sortedWith(scheduleDayOrder)
                    .map { it.session },
            nextUp =
                ordered
                    .filter { it.session.date > today && it.session.status == SessionStatus.PLANNED }
                    .minWithOrNull(compareBy<Ordered> { it.session.date }.then(scheduleDayOrder))
                    ?.session,
        )
    }

    /**
     * [sessions] holds the sessions read so far, with null for one that is gone, and [warnings] those of the checks
     * that have returned.
     */
    fun workoutCards(
        cards: CardSessions,
        today: LocalDate,
        performed: List<Performed>,
        live: Boolean,
        sessions: Map<String, Session?>,
        warnings: Map<OccurrenceKey, RecoveryPillModel?>,
        formats: HomeFormats,
        exercises: ReadExercises = ReadExercises(),
    ): Pair<List<WorkoutCardModel>, WorkoutCardModel?> {
        val dateFormat = DateTimeFormatter.ofPattern(formats.datePattern, formats.locale)
        val timeFormat = DateTimeFormatter.ofPattern(formats.timePattern, formats.locale)

        fun card(entry: ProjectionEntry.Session): WorkoutCardModel {
            // A workout finished on one device and still open on another counts as done.
            val records = performed.filter { it.occurrence == entry.occurrence }
            val record = records.firstOrNull { it.state != PerformedState.STARTED } ?: records.firstOrNull()
            val status = status(entry, record)
            val action = action(entry, status).takeUnless { live }
            val position = entry.position
            return WorkoutCardModel(
                key = entry.occurrence.cardKey(),
                occurrence = entry.occurrence,
                sessionName = entry.name,
                sessionNumber = entry.sessionNumber,
                date = date(entry.date, today, dateFormat),
                time =
                    entry.timeOfDayMinutes?.let {
                        LocalTime.of(it / MINUTES_PER_HOUR, it % MINUTES_PER_HOUR).format(timeFormat)
                    },
                length = length(sessions[entry.sessionId]),
                targets = targets(sessions[entry.sessionId], exercises),
                position =
                    CardPosition(
                        programName = entry.programName,
                        phaseName = position.phaseName.takeIf { position.phaseCount > 1 },
                        phaseNumber = position.phaseNumber,
                        phaseCount = position.phaseCount,
                        dayNumber = position.dayNumber,
                        dayCount = position.dayCount,
                    ),
                action = action,
                status = status,
                logId = record?.logId.takeIf { status == CardStatus.DONE || status == CardStatus.IN_PROGRESS },
                recoveryWarning = warnings[entry.occurrence].takeIf { action != null },
            )
        }

        return cards.today.map(::card) to cards.nextUp?.let(::card)
    }

    /** On the first card of today that is still to be done, else on the next-up card, else on their own. */
    fun placeMissed(
        cards: ScheduleCards,
        prompts: List<MissedPromptModel>,
    ): ScheduleCards {
        if (prompts.isEmpty()) return cards
        val host = cards.today.firstOrNull { it.status == null }
        return when {
            host != null -> {
                cards.copy(today = cards.today.map { if (it == host) it.copy(missedPrompts = prompts) else it })
            }

            cards.nextUp != null -> {
                cards.copy(nextUp = cards.nextUp.copy(missedPrompts = prompts))
            }

            else -> {
                cards.copy(standaloneMissed = prompts)
            }
        }
    }

    private fun status(
        entry: ProjectionEntry.Session,
        record: Performed?,
    ): CardStatus? =
        when {
            record?.state == PerformedState.STARTED -> CardStatus.IN_PROGRESS
            entry.status == SessionStatus.DONE -> CardStatus.DONE
            entry.status == SessionStatus.SKIPPED -> CardStatus.SKIPPED
            else -> null
        }

    private fun action(
        entry: ProjectionEntry.Session,
        status: CardStatus?,
    ): CardAction? =
        when {
            status != null -> null
            entry.status == SessionStatus.TODAY -> CardAction.START
            entry.status == SessionStatus.PLANNED -> CardAction.START_EARLY
            else -> null
        }

    private fun date(
        date: LocalDate,
        today: LocalDate,
        format: DateTimeFormatter,
    ): CardDate =
        when (date) {
            today -> CardDate.Today
            today.plusDays(1) -> CardDate.Tomorrow
            else -> CardDate.On(date.format(format))
        }

    private fun length(session: Session?): CardLength =
        when {
            session == null -> CardLength.Unknown
            session.blocks.isEmpty() -> CardLength.NoExercises
            else -> DurationEstimate.minutes(session)?.let(CardLength::Minutes) ?: CardLength.Unknown
        }

    /** Null while none of the session's exercises has been asked for. */
    private fun targets(
        session: Session?,
        exercises: ReadExercises,
    ): CardTargets? =
        session
            ?.blocks
            ?.takeIf { blocks -> blocks.isEmpty() || blocks.any { it.exerciseId in exercises.ids } }
            ?.let { CardTargets(TargetMuscles.of(it, exercises.byId)) }

    private fun OccurrenceKey.cardKey(): String =
        listOf(runId, slot.phaseId, slot.iteration, slot.dayId, sessionId).joinToString(":")

    fun currentEntry(snapshot: ActiveWorkoutSnapshot): SnapshotExercise? =
        snapshot.exercises.firstOrNull { it.entryId == snapshot.currentExerciseId }

    /** [known] holds the exercise of the current entry, unless it is gone. */
    fun activeWorkout(
        snapshot: ActiveWorkoutSnapshot,
        known: List<Exercise>,
    ): ActiveWorkoutModel =
        ActiveWorkoutModel(
            workoutId = snapshot.workoutId,
            name = snapshot.name,
            startedAt = snapshot.startedAt,
            statuses = snapshot.exercises.map { it.status },
            exercise =
                currentEntry(snapshot)?.let { entry ->
                    val working = entry.sets.filter { it.kind != SetKind.Known.WARMUP }
                    val index = working.indexOfFirst { it.id == snapshot.currentSetId }
                    ActiveExercise(
                        name = known.firstOrNull { it.id == entry.exerciseId }?.nameWith(entry.optionId)?.full,
                        setNumber = (index + 1).takeIf { it > 0 },
                        workingSets = working.size,
                    )
                },
        )
}
