package dk.rohden.denz.testing

import dk.rohden.denz.data.masterdata.ExerciseReferenceCheck
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map

/** What a program or log would report: [exercises] referred to, and [options] referred to by a log. */
class FakeExerciseReferences : ExerciseReferenceCheck {
    val exercises = MutableStateFlow(emptySet<String>())
    val options = MutableStateFlow(emptySet<String>())

    override fun observeExerciseReferenced(exerciseId: String): Flow<Boolean> = exercises.map { exerciseId in it }

    override fun observeOptionReferenced(optionId: String): Flow<Boolean> = options.map { optionId in it }
}
