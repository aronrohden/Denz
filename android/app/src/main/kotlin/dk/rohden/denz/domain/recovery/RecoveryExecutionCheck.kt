package dk.rohden.denz.domain.recovery

import java.time.Duration

data class RecoveryCandidate(
    val sessionId: String?,
    val programId: String?,
    val moment: Moment,
    val exerciseIds: List<String>,
)

data class PerformedRecoverySession(
    val logId: String,
    val sessionName: String?,
    val programId: String?,
    val programName: String?,
    val moment: Moment,
    val exerciseIds: List<String>,
) {
    init {
        require(moment.isTimed)
    }
}

data class PlannedRecoverySession(
    val programId: String,
    val programName: String,
    val sessionId: String,
    val sessionName: String?,
    val moment: Moment,
    val muscles: MuscleSet,
)

sealed interface RecoverySessionReference {
    val id: String
    val sessionName: String?
    val programId: String?
    val programName: String?
    val moment: Moment

    data class Performed(
        override val id: String,
        override val sessionName: String?,
        override val programId: String?,
        override val programName: String?,
        override val moment: Moment,
    ) : RecoverySessionReference

    data class Planned(
        override val id: String,
        override val sessionName: String?,
        override val programId: String?,
        override val programName: String?,
        override val moment: Moment,
    ) : RecoverySessionReference
}

enum class RecoveryWarningDirection {
    BEFORE,
    AFTER,
}

data class RecoveryWarning(
    val muscleId: String,
    val otherRef: RecoverySessionReference,
    val direction: RecoveryWarningDirection,
    val elapsed: Duration,
    val required: Duration,
)

object RecoveryExecutionCheck {
    /**
     * Checks a candidate against only the performed and planned records supplied by its caller and returns warnings;
     * there is no blocking result in any recovery mode.
     *
     * `scheduling-calendar` supplies performed sessions from logs and projected sessions from its caller-chosen window
     * of today −7 through today +14 days. `workout-logging` supplies performed workouts from the last 7 days and
     * projected sessions from the next 7 days. This check does not load records or choose either window. Performed
     * sessions must use their actual instant converted with `Moment.at(instant, phoneZone)`; projected or candidate
     * sessions without a time of day must use `Moment.dateOnly(date)`. Callers exclude the candidate's own projection.
     * Other-program planned sessions are considered only when both `crossProgram` and the saved setting are on;
     * performed sessions from any program always count. `Off` returns no warnings.
     */
    fun check(
        candidate: RecoveryCandidate,
        performed: List<PerformedRecoverySession>,
        planned: List<PlannedRecoverySession>,
        inputs: RecoveryInputs,
        crossProgram: Boolean,
    ): List<RecoveryWarning> {
        if (inputs.mode == RecoveryMode.OFF) return emptyList()

        val candidateMuscles = candidateMuscles(candidate, inputs)
        val relevantPlanned = relevantPlanned(candidate, planned, crossProgram, inputs)
        return candidateMuscles.flatMap { muscleIndex ->
            warningsForMuscle(candidate, performed, relevantPlanned, inputs, muscleIndex)
        }
    }

    private fun candidateMuscles(
        candidate: RecoveryCandidate,
        inputs: RecoveryInputs,
    ): Set<Int> =
        candidate.exerciseIds
            .asSequence()
            .flatMap { inputs.musclesForExercise(it).indexes().asSequence() }
            .toSet()

    private fun relevantPlanned(
        candidate: RecoveryCandidate,
        planned: List<PlannedRecoverySession>,
        crossProgram: Boolean,
        inputs: RecoveryInputs,
    ): List<PlannedRecoverySession> {
        val includeOtherPrograms = crossProgram && inputs.crossProgramRecovery
        return planned.filter { session ->
            val sameProgram = candidate.programId != null && session.programId == candidate.programId
            sameProgram || includeOtherPrograms
        }
    }

    private fun warningsForMuscle(
        candidate: RecoveryCandidate,
        performed: List<PerformedRecoverySession>,
        planned: List<PlannedRecoverySession>,
        inputs: RecoveryInputs,
        muscleIndex: Int,
    ): List<RecoveryWarning> {
        val muscle = inputs.muscleAt(muscleIndex)
        val required = Duration.ofHours(muscle.recoveryHours.toLong())
        val earlier = nearestEarlier(candidate, performed, planned, inputs, muscleIndex)
        val later = nearestLater(candidate, planned, muscleIndex)
        return listOfNotNull(
            earlier?.let { warningIfTooSoon(candidate, it, muscle.id, required, RecoveryWarningDirection.BEFORE) },
            later?.let { warningIfTooSoon(candidate, it, muscle.id, required, RecoveryWarningDirection.AFTER) },
        )
    }

    private fun nearestEarlier(
        candidate: RecoveryCandidate,
        performed: List<PerformedRecoverySession>,
        planned: List<PlannedRecoverySession>,
        inputs: RecoveryInputs,
        muscleIndex: Int,
    ): NearbySession? {
        val performedMatches =
            performed
                .asSequence()
                .filter {
                    it.moment.compareForCandidateOrder(candidate.moment) <= 0 &&
                        it.exerciseIds.any { id -> inputs.musclesForExercise(id).contains(muscleIndex) }
                }.map { session ->
                    NearbySession(
                        session.moment,
                        RecoverySessionReference.Performed(
                            session.logId,
                            session.sessionName,
                            session.programId,
                            session.programName,
                            session.moment,
                        ),
                    )
                }
        val plannedMatches =
            planned
                .asSequence()
                .filter {
                    it.muscles.contains(muscleIndex) &&
                        it.moment.compareForCandidateOrder(candidate.moment) <= 0
                }.map { session -> session.nearby() }
        return (performedMatches + plannedMatches).maxWithOrNull(
            compareBy<NearbySession> {
                it.moment
            }.thenBy { it.reference.id },
        )
    }

    private fun nearestLater(
        candidate: RecoveryCandidate,
        planned: List<PlannedRecoverySession>,
        muscleIndex: Int,
    ): NearbySession? =
        planned
            .asSequence()
            .filter {
                it.muscles.contains(muscleIndex) &&
                    it.moment.compareForCandidateOrder(candidate.moment) > 0
            }.map { it.nearby() }
            .minWithOrNull(compareBy<NearbySession> { it.moment }.thenBy { it.reference.id })

    private fun PlannedRecoverySession.nearby() =
        NearbySession(
            moment,
            RecoverySessionReference.Planned(sessionId, sessionName, programId, programName, moment),
        )

    private fun warningIfTooSoon(
        candidate: RecoveryCandidate,
        other: NearbySession,
        muscleId: String,
        required: Duration,
        direction: RecoveryWarningDirection,
    ): RecoveryWarning? {
        val elapsed =
            if (direction == RecoveryWarningDirection.BEFORE) {
                candidate.moment.elapsedSince(other.moment)
            } else {
                other.moment.elapsedSince(candidate.moment)
            }
        return if (elapsed <
            required
        ) {
            RecoveryWarning(muscleId, other.reference, direction, elapsed, required)
        } else {
            null
        }
    }

    private data class NearbySession(
        val moment: Moment,
        val reference: RecoverySessionReference,
    )
}

/** An untimed candidate identifies a calendar day, so timed sessions on that day have no known order against it. */
private fun Moment.compareForCandidateOrder(other: Moment): Int =
    if (!isTimed || !other.isTimed) {
        date.compareTo(other.date)
    } else {
        compareTo(other)
    }
