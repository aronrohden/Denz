package dk.rohden.denz.notifications.reminders

import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.schedule.WorkoutLoggingBridge
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.notifications.NotificationCategory
import dk.rohden.denz.notifications.NotificationGate
import dk.rohden.denz.notifications.NotificationPrefs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

private val reminderCategories =
    listOf(
        NotificationCategory.WORKOUT_REMINDERS,
        NotificationCategory.PIN_BEFORE_START,
        NotificationCategory.MISSED_SESSIONS,
    )

/** What the reminder rules judge, read from the device alone. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReminderInputs
    @Inject
    constructor(
        private val schedules: ScheduleSource,
        private val logging: WorkoutLoggingBridge,
        private val prefs: NotificationPrefs,
        private val gate: NotificationGate,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        fun observe(): Flow<ReminderFacts> {
            val schedule = schedules.observeProjections()
            val startedToday =
                schedule
                    .map { it.today.date.toEpochDay() }
                    .distinctUntilChanged()
                    .flatMapLatest { logging.observePerformedInRange(it, it) }
                    .map { it.isNotEmpty() }
                    .distinctUntilChanged()
            val allowed =
                combine(reminderCategories.map(gate::observeEnabled)) { enabled ->
                    reminderCategories.filterIndexed { index, _ -> enabled[index] }.toSet()
                }.distinctUntilChanged()
            return combine(schedule, startedToday, logging.activeWorkout, prefs.observe(), allowed) {
                snapshot,
                started,
                active,
                settings,
                categories,
                ->
                ReminderFacts(
                    today = snapshot.today.date,
                    zone = snapshot.today.zone,
                    settings = settings,
                    allowed = categories,
                    sessions = snapshot.openToday(),
                    startedToday = started,
                    workoutActive = active,
                    missed = snapshot.missed(),
                )
            }.distinctUntilChanged()
                .flowOn(dispatcher)
        }

        private fun ScheduleSnapshot.openToday(): List<ReminderSession> =
            projections
                .flatMap { it.sessions }
                .filter { it.date == today.date && it.status == SessionStatus.TODAY }
                .map { ReminderSession(it.occurrence, it.name, it.sessionNumber, it.timeOfDayMinutes) }

        private fun ScheduleSnapshot.missed(): List<MissedSession> =
            pendingMissedByProgram.values.flatten().map {
                MissedSession(it.occurrence, it.programId, it.name, it.sessionNumber, it.date)
            }
    }
