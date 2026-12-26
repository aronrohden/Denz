package dk.rohden.denz.data.masterdata

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf

/**
 * Tells which exercises and options other features refer to. A feature that stores such references contributes one to
 * the set; what is referred to can only be archived, and its meaning cannot change.
 */
interface ExerciseReferenceCheck {
    /** Whether a program or a log refers to the exercise. */
    fun observeExerciseReferenced(exerciseId: String): Flow<Boolean>

    /** Whether a log refers to the option. */
    fun observeOptionReferenced(optionId: String): Flow<Boolean>
}

internal fun Set<ExerciseReferenceCheck>.observeExerciseReferenced(id: String): Flow<Boolean> =
    any(map { it.observeExerciseReferenced(id) })

internal fun Set<ExerciseReferenceCheck>.observeOptionReferenced(id: String): Flow<Boolean> =
    any(map { it.observeOptionReferenced(id) })

// Combining nothing would never give an answer.
private fun any(answers: List<Flow<Boolean>>): Flow<Boolean> =
    if (answers.isEmpty()) flowOf(false) else combine(answers) { values -> values.any { it } }
