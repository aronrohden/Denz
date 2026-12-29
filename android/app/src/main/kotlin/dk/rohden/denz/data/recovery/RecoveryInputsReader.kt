package dk.rohden.denz.data.recovery

import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.masterdata.ExerciseEntity
import dk.rohden.denz.data.masterdata.MuscleGroupEntity
import dk.rohden.denz.data.user.UserPreferencesEntity
import dk.rohden.denz.di.DefaultDispatcher
import dk.rohden.denz.domain.exercise.DEFAULT_RECOVERY_HOURS
import dk.rohden.denz.domain.recovery.RecoveryInputs
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.domain.recovery.RecoveryMuscle
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import kotlin.math.roundToInt

class RecoveryInputsReader
    @Inject
    constructor(
        private val database: DenzDatabase,
        @DefaultDispatcher private val dispatcher: CoroutineDispatcher,
    ) {
        private var versionedInputs: RecoveryInputs? = null
        private var nextVersion = 0L

        fun observe(): Flow<RecoveryInputs> =
            combine(
                database.muscleGroupDao().observeLive(),
                database.exerciseDao().observeLive(),
                database.userPreferencesDao().observeLive(),
                ::RawInputs,
            ).map(::toInputs)
                .distinctUntilChanged()
                .map(::versionIfChanged)
                .flowOn(dispatcher)

        private fun versionIfChanged(inputs: RecoveryInputs): RecoveryInputs =
            synchronized(this) {
                val previous = versionedInputs
                if (previous?.copy(version = 0) == inputs) {
                    previous
                } else {
                    inputs.copy(version = ++nextVersion).also { versionedInputs = it }
                }
            }

        private fun toInputs(raw: RawInputs): RecoveryInputs {
            val muscles =
                raw.muscles.mapNotNull { group ->
                    val hours = sanitizedRecoveryHours(group.recoverySeconds)
                    RecoveryMuscle(group.id, group.name, hours).takeIf { hours > 0 }
                }
            val tags =
                raw.exercises.associate { exercise ->
                    exercise.id to
                        listOf(
                            exercise.primaryMuscleId,
                            exercise.secondaryMuscleId,
                            exercise.tertiaryMuscleId,
                        )
                }
            val modeCode = raw.preferences?.recoveryMode ?: RecoveryMode.WARN.code
            val mode = RecoveryMode.fromCode(modeCode)
            return RecoveryInputs.create(
                muscles = muscles,
                exerciseTags = tags,
                mode = mode,
                crossProgramRecovery = raw.preferences?.crossProgramRecovery ?: false,
            )
        }

        private data class RawInputs(
            val muscles: List<MuscleGroupEntity>,
            val exercises: List<ExerciseEntity>,
            val preferences: UserPreferencesEntity?,
        )
    }

internal fun sanitizedRecoveryHours(seconds: Double): Int =
    when {
        !seconds.isFinite() || seconds < 0.0 -> DEFAULT_RECOVERY_HOURS
        seconds > MAX_RECOVERY_SECONDS -> MAX_RECOVERY_HOURS
        else -> (seconds / SECONDS_PER_HOUR).roundToInt().coerceIn(0, MAX_RECOVERY_HOURS)
    }

private const val SECONDS_PER_HOUR = 3_600.0
private const val MAX_RECOVERY_SECONDS = 168.0 * SECONDS_PER_HOUR
private const val MAX_RECOVERY_HOURS = 168
