package dk.rohden.denz.data.workout

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.gym.DefaultGym
import dk.rohden.denz.domain.gym.DefaultGymResolver
import dk.rohden.denz.domain.gym.GymCandidate
import dk.rohden.denz.domain.program.phaseOfDay
import dk.rohden.denz.domain.program.session
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.workout.PlannedSource
import dk.rohden.denz.domain.workout.SnapshotBuilder
import dk.rohden.denz.domain.workout.Workout
import dk.rohden.denz.domain.workout.WorkoutStart
import dk.rohden.denz.domain.workout.WorkoutState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

/** Starts and takes over workouts. All are refused while this install has an active one. */
@Singleton
class WorkoutStarter
    @Inject
    constructor(
        private val database: DenzDatabase,
        private val store: ActiveWorkoutStore,
        private val programs: ProgramRepository,
        private val installId: InstallId,
        private val idGenerator: IdGenerator,
        private val clock: Clock,
        private val zoneProvider: ScheduleZoneProvider,
        @ApplicationContext private val context: Context,
    ) {
        private val starting = Mutex()

        /** The new workout's id, or null when it was refused or the planned session is gone. */
        suspend fun startPlanned(occurrence: OccurrenceKey): String? =
            startUnlessActive {
                plannedSource(occurrence)?.let { (source, name) ->
                    SnapshotBuilder.planned(start(name), source, idGenerator::newId)
                }
            }

        /** The new workout's id, or null when it was refused. */
        suspend fun startQuick(): String? =
            startUnlessActive {
                SnapshotBuilder.quick(start(context.getString(R.string.workout_quick_name)), idGenerator::newId)
            }

        /** Takes over a workout that is active on another install. False when it was refused. */
        suspend fun continueHere(workoutId: String): Boolean =
            starting.withLock {
                store.ensureLoaded()
                val other =
                    database
                        .workoutDao()
                        .findIncludingDeleted(workoutId)
                        ?.toWorkout()
                        ?.takeIf { it.state == WorkoutState.Known.ACTIVE && it.discardedAt == null }
                if (store.workout.value != null || other == null) return@withLock false
                store.takeOver(other)
                true
            }

        private suspend fun startUnlessActive(build: suspend () -> Workout?): String? =
            starting.withLock {
                store.ensureLoaded()
                if (store.workout.value != null) return@withLock null
                build()?.also { store.start(it) }?.id
            }

        private suspend fun start(name: String): WorkoutStart {
            val gym = defaultGym()
            return WorkoutStart(
                name = name,
                startedAt = clock.instant().truncatedTo(ChronoUnit.MILLIS),
                zoneId = zoneProvider.current().id,
                ownerInstallId = installId.get(),
                gymId = gym?.id,
                gymName = gym?.name,
            )
        }

        private suspend fun defaultGym() =
            database.gymDao().findLive().let { gyms ->
                val chosen = database.userPreferencesDao().findLive()?.defaultGymId
                val default = DefaultGymResolver.resolve(gyms.map { GymCandidate(it.id, it.createdAt) }, chosen)
                (default as? DefaultGym.Stored)?.let { stored -> gyms.first { it.id == stored.id } }
            }

        /** The source and the workout's name. */
        private suspend fun plannedSource(occurrence: OccurrenceKey): Pair<PlannedSource, String>? {
            val program =
                database
                    .programRunDao()
                    .findByIdIncludingDeleted(occurrence.runId)
                    ?.let { programs.observeTree(it.programId).first() }
            val session = program?.session(occurrence.sessionId)
            val phase = program?.phaseOfDay(occurrence.slot.dayId)
            return if (program == null || session == null || phase == null) {
                null
            } else {
                val day = phase.days.first { it.id == occurrence.slot.dayId }
                val name =
                    session.name
                        ?: context.getString(R.string.program_session, day.sessions.indexOf(session) + 1)
                PlannedSource(
                    occurrence = occurrence,
                    programId = program.id,
                    programName = program.name,
                    phaseName =
                        phase.name ?: context.getString(R.string.program_phase, program.phases.indexOf(phase) + 1),
                    dayLabel = context.getString(R.string.program_day, phase.days.indexOf(day) + 1),
                    session = session,
                ) to name
            }
        }
    }
