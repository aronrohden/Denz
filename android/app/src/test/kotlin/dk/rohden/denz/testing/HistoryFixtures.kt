package dk.rohden.denz.testing

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.progress.EquipmentRef
import dk.rohden.denz.data.progress.TrainedExercise
import dk.rohden.denz.data.progress.TrainedHistory
import dk.rohden.denz.domain.progress.MuscleRef
import dk.rohden.denz.domain.records.RecordKey
import dk.rohden.denz.progress.ui.AllExercisesViewModel
import kotlinx.coroutines.flow.Flow
import kotlin.coroutines.EmptyCoroutineContext

internal val CHEST = MuscleRef("chest", "Chest", "muscle.chest")
internal val TRICEPS = MuscleRef("triceps", "Triceps", "muscle.triceps")
internal val QUADS = MuscleRef("quads", "Quads", "muscle.quads")

internal val BARBELL = EquipmentRef("barbell", "Barbell")
internal val DUMBBELL = EquipmentRef("dumbbell", "Dumbbell")

internal fun trained(
    movement: String,
    equipment: EquipmentRef = BARBELL,
    vararg muscles: MuscleRef,
    variation: String? = null,
    alternateNames: List<String> = emptyList(),
    daysAgo: Long = 1,
): TrainedExercise {
    val parts = listOfNotNull(variation, equipment.name, movement)
    return TrainedExercise(
        key = RecordKey(listOfNotNull(variation, movement).joinToString("-"), equipment.id),
        name = parts.joinToString(" "),
        lastTrained = TREND_TODAY.minusDays(daysAgo),
        nameParts = parts,
        alternateNames = alternateNames,
        muscles = muscles.toList(),
        equipment = equipment,
    )
}

internal val barbellPress =
    trained("Chest Press", BARBELL, CHEST, TRICEPS, alternateNames = listOf("Bench Press"))
internal val inclinePress =
    trained(
        "Chest Press",
        DUMBBELL,
        CHEST,
        variation = "Incline",
        alternateNames = listOf("Bench Press"),
        daysAgo = 2,
    )
internal val squat = trained("Squat", BARBELL, QUADS, daysAgo = 3)

internal fun history(
    vararg exercises: TrainedExercise = arrayOf(barbellPress, inclinePress, squat),
    complete: Boolean = true,
) = TrainedHistory(exercises.toList(), complete)

internal fun allExercisesViewModel(
    history: Flow<TrainedHistory>,
    saved: SavedStateHandle = SavedStateHandle(),
) = AllExercisesViewModel(saved, history, EmptyCoroutineContext)
