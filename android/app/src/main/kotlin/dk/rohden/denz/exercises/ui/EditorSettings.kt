package dk.rohden.denz.exercises.ui

import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.data.masterdata.Exercise
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.domain.exercise.DEFAULT_COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType

private const val TRACKING = "trackingType"
private const val ICON = "icon"
private const val COOLDOWN = "cooldownSeconds"

/** The tracking type, icon and cooldown. Each is stored as soon as it is picked. */
class EditorSettings internal constructor(
    private val savedState: SavedStateHandle,
    private val exerciseId: String,
    private val repository: ExerciseRepository,
    private val stored: () -> Exercise?,
    private val locked: () -> Boolean,
    private val changed: () -> Unit,
) {
    private fun readOnly(exercise: Exercise?) = exercise?.unsupported == true || locked()

    internal fun trackingType(): TrackingType {
        val exercise = stored()
        val draft = savedState.get<String>(TRACKING)?.takeUnless { readOnly(exercise) }
        return draft?.let(TrackingType::fromCode) ?: exercise?.trackingType ?: TrackingType.Known.REPS_WEIGHT
    }

    /** Null when the icon follows the tracking type. */
    internal fun pickedIcon(): ExerciseIcon? = ExerciseIcon.fromCode(savedState[ICON]) ?: stored()?.pickedIcon

    internal fun icon(): ExerciseIcon =
        pickedIcon() ?: (trackingType() as? TrackingType.Known)?.defaultIcon ?: ExerciseIcon.REPS_WEIGHT

    internal fun cooldownSeconds(): Int =
        savedState[COOLDOWN] ?: stored()?.cooldownSeconds ?: DEFAULT_COOLDOWN_SECONDS.toInt()

    fun setTrackingType(type: TrackingType.Known) {
        if (readOnly(stored())) return
        savedState[TRACKING] = type.code
        changed()
        repository.setTrackingType(exerciseId, type)
    }

    fun setIcon(icon: ExerciseIcon) {
        savedState[ICON] = icon.code
        changed()
        repository.setIcon(exerciseId, icon)
    }

    fun setCooldown(seconds: Int) {
        savedState[COOLDOWN] = seconds
        changed()
        repository.setCooldown(exerciseId, seconds)
    }
}
