package dk.rohden.denz.domain.recovery

import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session

object PlanRecoveryChecker {
    fun check(
        program: Program,
        inputs: RecoveryInputs,
    ): RecoveryReport = RecoveryMemo().check(program, inputs)

    internal fun checkPhase(
        phase: CompiledPhase,
        inputs: RecoveryInputs,
    ): List<RecoveryConflict> {
        val previous = mutableMapOf<Int, SessionSlot>()
        val conflicts = mutableListOf<RecoveryConflict>()
        phase.slots.forEach { later ->
            later.muscles.indexes().forEach { muscleIndex ->
                val muscle = inputs.muscleAt(muscleIndex)
                val earlier = previous[muscleIndex]
                if (earlier != null) {
                    conflict(earlier, later, muscle, ConflictKind.IN_PHASE)?.let(conflicts::add)
                }
                previous[muscleIndex] = later
            }
        }
        return conflicts
    }

    internal fun wrapAroundConflicts(
        phase: PhaseRecoveryResult,
        inputs: RecoveryInputs,
    ): List<RecoveryConflict> {
        val compiled = phase.compiled
        if (!compiled.forever && (compiled.repetitions ?: 1) <= 1) return emptyList()

        return phase.firstAndLastOccurrences.mapNotNull { (muscleIndex, occurrences) ->
            val earlier = occurrences.last
            val later = occurrences.first.copy(dayIndex = compiled.cycleDays + occurrences.first.dayIndex)
            val muscle = inputs.muscleAt(muscleIndex)
            conflict(earlier, later, muscle, ConflictKind.WRAP_AROUND)
        }
    }

    internal fun transitionConflict(
        earlier: SessionSlot,
        later: SessionSlot,
        muscle: RecoveryMuscle,
    ): RecoveryConflict? = conflict(earlier, later, muscle, ConflictKind.TRANSITION)

    private fun conflict(
        earlier: SessionSlot,
        later: SessionSlot,
        muscle: RecoveryMuscle,
        kind: ConflictKind,
    ): RecoveryConflict? {
        val elapsed = elapsedMinutes(earlier, later)
        val required = muscle.recoveryHours * 60
        if (elapsed >= required) return null

        return RecoveryConflict(
            key = ConflictKey(muscle.id, earlier.sessionId, later.sessionId, kind),
            muscleId = muscle.id,
            earlierSessionId = earlier.sessionId,
            laterSessionId = later.sessionId,
            elapsedMinutes = elapsed,
            requiredMinutes = required,
        )
    }
}

data class PhaseFingerprint(
    val dayIds: List<String>,
    val restDays: List<Boolean>,
    val orderedSessions: List<SessionFingerprint>,
    val length: PhaseLength,
    val repeatCount: Int?,
    val gapDays: Int,
    val inputsVersion: Long,
)

data class SessionFingerprint(
    val dayId: String,
    val sessionId: String,
    val timeMinutes: Int?,
    val muscleSet: MuscleSet,
)

data class PhaseRecoveryResult(
    val compiled: CompiledPhase,
    val inPhaseConflicts: List<RecoveryConflict>,
    val firstAndLastOccurrences: Map<Int, MuscleOccurrences>,
)

data class MuscleOccurrences(
    val first: SessionSlot,
    val last: SessionSlot,
)

/** Per-owner cache. Access is serialized on this instance. */
class RecoveryMemo {
    private val sessionMuscles = mutableMapOf<String, SessionCacheEntry>()
    private val phases = mutableMapOf<String, PhaseCacheEntry>()

    @Volatile
    internal var sessionMuscleBuildCount = 0
        private set

    @Volatile
    internal var phaseBuildCount = 0
        private set

    @Synchronized
    fun check(
        program: Program,
        inputs: RecoveryInputs,
    ): RecoveryReport {
        val liveSessionIds =
            program.phases.flatMap { phase -> phase.days.flatMap { day -> day.sessions.map { it.id } } }.toSet()
        retainSessions(liveSessionIds)
        val livePhaseIds = program.phases.mapTo(mutableSetOf()) { it.id }
        phases.keys.retainAll(livePhaseIds)
        val conflicts = mutableListOf<RecoveryConflict>()
        var phaseStartDay = 0
        val lastSeen = mutableMapOf<Int, SessionSlot>()
        program.phases.forEach { phase ->
            val sessionSets =
                phase.days
                    .flatMap { day -> day.sessions.map { it.id to muscles(it, inputs) } }
                    .toMap()
            val fingerprint = fingerprint(phase, inputs, sessionSets)
            val cached = phases[phase.id]?.takeIf { it.fingerprint == fingerprint }
            val result =
                cached?.result ?: run {
                    val compiled =
                        SequenceCompiler.compile(phase) { session ->
                            sessionSets[session.id] ?: MuscleSet.EMPTY
                        }
                    PhaseRecoveryResult(
                        compiled = compiled,
                        inPhaseConflicts = PlanRecoveryChecker.checkPhase(compiled, inputs),
                        firstAndLastOccurrences = occurrences(compiled),
                    ).also {
                        phaseBuildCount++
                        phases[phase.id] = PhaseCacheEntry(fingerprint, it)
                    }
                }
            conflicts += result.inPhaseConflicts
            conflicts += PlanRecoveryChecker.wrapAroundConflicts(result, inputs)

            result.firstAndLastOccurrences.forEach { (muscleIndex, occurrences) ->
                val earlier = lastSeen[muscleIndex]
                if (earlier != null) {
                    val first = occurrences.first
                    val later = first.copy(dayIndex = phaseStartDay + first.dayIndex)
                    PlanRecoveryChecker
                        .transitionConflict(earlier, later, inputs.muscleAt(muscleIndex))
                        ?.let(conflicts::add)
                }
            }

            result.compiled.repetitions?.let { repetitions ->
                result.firstAndLastOccurrences.forEach { (muscleIndex, occurrences) ->
                    val last = occurrences.last
                    lastSeen[muscleIndex] =
                        last.copy(
                            dayIndex =
                                phaseStartDay +
                                    (repetitions - 1) * result.compiled.cycleDays +
                                    last.dayIndex,
                        )
                }
                phaseStartDay += repetitions * result.compiled.cycleDays + result.compiled.gapDays
            }
        }
        return RecoveryReport(conflicts)
    }

    @Synchronized
    fun retainSessions(sessionIds: Set<String>) {
        sessionMuscles.keys.retainAll(sessionIds)
    }

    @Synchronized
    fun musclesFor(
        session: Session,
        inputs: RecoveryInputs,
    ): MuscleSet = muscles(session, inputs)

    private fun muscles(
        session: Session,
        inputs: RecoveryInputs,
    ): MuscleSet {
        val exerciseIds = session.blocks.map { it.exerciseId }
        val resolvedExercises = session.blocks.map { it.exercise != null }
        val cached = sessionMuscles[session.id]
        if (
            cached?.exerciseIds == exerciseIds &&
            cached.resolvedExercises == resolvedExercises &&
            cached.inputsVersion == inputs.version
        ) {
            return cached.muscles
        }
        val muscles =
            session.blocks.fold(MuscleSet.EMPTY) { result, block ->
                if (block.exercise == null) result else result.union(inputs.musclesForExercise(block.exerciseId))
            }
        sessionMuscleBuildCount++
        sessionMuscles[session.id] = SessionCacheEntry(exerciseIds, resolvedExercises, inputs.version, muscles)
        return muscles
    }

    private fun fingerprint(
        phase: Phase,
        inputs: RecoveryInputs,
        sessionSets: Map<String, MuscleSet>,
    ): PhaseFingerprint =
        PhaseFingerprint(
            dayIds = phase.days.map { it.id },
            restDays = phase.days.map { it.rest },
            orderedSessions =
                phase.days.flatMap { day ->
                    day.sessions.map { session ->
                        SessionFingerprint(
                            dayId = day.id,
                            sessionId = session.id,
                            timeMinutes = session.timeOfDayMinutes?.takeIf { it in VALID_SESSION_MINUTES },
                            muscleSet = sessionSets[session.id] ?: MuscleSet.EMPTY,
                        )
                    }
                },
            length = phase.length,
            repeatCount = sanitizedRepeatCount(phase.length),
            gapDays = phase.gapDays.coerceIn(VALID_GAP_DAYS),
            inputsVersion = inputs.version,
        )

    private fun occurrences(phase: CompiledPhase): Map<Int, MuscleOccurrences> {
        val result = mutableMapOf<Int, MuscleOccurrences>()
        phase.slots.forEach { slot ->
            slot.muscles.indexes().forEach { muscleIndex ->
                val previous = result[muscleIndex]
                result[muscleIndex] =
                    if (previous == null) {
                        MuscleOccurrences(slot, slot)
                    } else {
                        previous.copy(last = slot)
                    }
            }
        }
        return result
    }

    private data class SessionCacheEntry(
        val exerciseIds: List<String>,
        val resolvedExercises: List<Boolean>,
        val inputsVersion: Long,
        val muscles: MuscleSet,
    )

    private data class PhaseCacheEntry(
        val fingerprint: PhaseFingerprint,
        val result: PhaseRecoveryResult,
    )
}
