package dk.rohden.denz.home.ui

import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.ProjectionEntry
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart

/** The workout cards, and whether there is no active program to plan any. */
internal data class ScheduleCards(
    val today: List<WorkoutCardModel>,
    val nextUp: WorkoutCardModel?,
    val noActiveProgram: Boolean,
)

private data class LiveWorkout(
    /** Null while there is none. */
    val id: String?,
)

private data class Planned(
    val snapshot: ScheduleSnapshot,
    val performed: List<Performed>,
    val live: LiveWorkout,
) {
    val cards = HomeMapper.cardSessions(snapshot, performed, live.id)
}

/**
 * The cards of [snapshots]. A card is there at once; its session and its recovery warning join when they have been
 * read, and stay while they are read again.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun HomeSchedule.cards(
    snapshots: Flow<ScheduleSnapshot>,
    liveWorkoutId: Flow<String?>,
    formats: Flow<HomeFormats>,
): Flow<ScheduleCards> {
    val performed =
        snapshots
            .map { it.today.date }
            .distinctUntilChanged()
            .flatMapLatest { day -> observePerformed(day).catch { emit(emptyList()) } }
    val planned =
        combine(snapshots, performed, liveWorkoutId.distinctUntilChanged().map(::LiveWorkout), ::Planned)
    return planned.toScheduleCards(this, formats)
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun Flow<Planned>.toScheduleCards(
    schedule: HomeSchedule,
    formats: Flow<HomeFormats>,
): Flow<ScheduleCards> =
    combine(
        this,
        schedule.sessions(map { planned -> planned.cards.all.mapTo(mutableSetOf()) { it.sessionId } }),
        schedule.startWarnings(this),
        formats,
    ) { planned, sessions, warnings, format ->
        val (today, nextUp) =
            HomeMapper.workoutCards(
                cards = planned.cards,
                today = planned.snapshot.today.date,
                performed = planned.performed,
                live = planned.live.id != null,
                sessions = sessions,
                warnings = warnings,
                formats = format,
            )
        ScheduleCards(today, nextUp, planned.snapshot.projections.isEmpty())
    }.distinctUntilChanged()

@OptIn(ExperimentalCoroutinesApi::class)
private fun HomeSchedule.sessions(ids: Flow<Set<String>>): Flow<Map<String, Session?>> {
    val read = mutableMapOf<String, Session?>()
    return ids.distinctUntilChanged().flatMapLatest { wanted ->
        read.keys.retainAll(wanted)
        if (wanted.isEmpty()) {
            flowOf(emptyMap())
        } else {
            combine(
                wanted.map { id ->
                    observeSession(id)
                        .catch { emit(null) }
                        .onEach { read[id] = it }
                        .map {}
                        .onStart { emit(Unit) }
                },
            ) { read.toMap() }
        }
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
private fun HomeSchedule.startWarnings(planned: Flow<Planned>): Flow<Map<OccurrenceKey, RecoveryPillModel?>> =
    combine(planned, observeMinutes()) { latest, _ -> latest }
        .conflate()
        .mapLatest { latest ->
            if (latest.live.id != null) {
                emptyMap()
            } else {
                latest.cards.all
                    .filter { it.status == SessionStatus.TODAY || it.status == SessionStatus.PLANNED }
                    .associate { it.occurrence to warningOrNone(latest.snapshot, it) }
            }
        }.onStart { emit(emptyMap()) }

/** A check that fails leaves its card without a warning, as the start never waits for one. */
private suspend fun HomeSchedule.warningOrNone(
    snapshot: ScheduleSnapshot,
    session: ProjectionEntry.Session,
): RecoveryPillModel? =
    try {
        startWarning(snapshot, session)
    } catch (cancellation: CancellationException) {
        throw cancellation
    } catch (_: Exception) {
        null
    }
