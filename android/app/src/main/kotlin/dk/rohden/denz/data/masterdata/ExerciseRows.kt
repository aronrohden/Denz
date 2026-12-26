package dk.rohden.denz.data.masterdata

import dk.rohden.denz.data.sync.changeField
import dk.rohden.denz.data.sync.newSyncedMetadata
import dk.rohden.denz.domain.exercise.ALTERNATE_NAMES_SEPARATOR
import dk.rohden.denz.domain.exercise.COOLDOWN_SECONDS
import dk.rohden.denz.domain.exercise.ExerciseIcon
import dk.rohden.denz.domain.exercise.TrackingType
import java.time.Instant

// How the stored row of an exercise is made and changed. Each field keeps its own change time.

internal fun newExercise(
    id: String,
    movement: String,
    new: NewExercise,
    now: Instant,
    changedAt: Instant = now,
    defaultKey: String? = null,
): ExerciseEntity {
    val metadata = newSyncedMetadata(id, now)
    return ExerciseEntity(
        id = metadata.id,
        createdAt = metadata.createdAt,
        updatedAt = metadata.updatedAt,
        deletedAt = metadata.deletedAt,
        localRevision = metadata.localRevision,
        syncedRevision = metadata.syncedRevision,
        movement = movement,
        movementChangedAt = changedAt,
        variation1Id = new.variationIds.getOrNull(0),
        variation1IdChangedAt = changedAt,
        variation2Id = new.variationIds.getOrNull(1),
        variation2IdChangedAt = changedAt,
        alsoKnownAs = new.alternateNames.joined(),
        alsoKnownAsChangedAt = changedAt,
        icon = new.icon?.code,
        iconChangedAt = changedAt,
        trackingType = new.trackingType.code,
        trackingTypeChangedAt = changedAt,
        primaryMuscleId = new.muscleIds.getOrNull(0),
        primaryMuscleIdChangedAt = changedAt,
        secondaryMuscleId = new.muscleIds.getOrNull(1),
        secondaryMuscleIdChangedAt = changedAt,
        tertiaryMuscleId = new.muscleIds.getOrNull(2),
        tertiaryMuscleIdChangedAt = changedAt,
        cooldownSeconds = new.cooldownSeconds.toDouble(),
        cooldownSecondsChangedAt = changedAt,
        archived = false,
        archivedChangedAt = changedAt,
        defaultKey = defaultKey,
        defaultKeyChangedAt = changedAt,
    )
}

internal fun ExerciseEntity.withMovement(
    movement: String,
    now: Instant,
) = changed(this.movement, movement, movementChangedAt, now) { copy(movement = movement, movementChangedAt = it) }

internal fun ExerciseEntity.withVariations(
    ids: List<String>,
    now: Instant,
): ExerciseEntity {
    val first = ids.getOrNull(0)
    val second = ids.getOrNull(1)
    return changed(variation1Id, first, variation1IdChangedAt, now) {
        copy(variation1Id = first, variation1IdChangedAt = it)
    }.run {
        changed(variation2Id, second, variation2IdChangedAt, now) {
            copy(variation2Id = second, variation2IdChangedAt = it)
        }
    }
}

internal fun ExerciseEntity.withMuscles(
    ids: List<String>,
    now: Instant,
): ExerciseEntity {
    val primary = ids.getOrNull(0)
    val secondary = ids.getOrNull(1)
    val tertiary = ids.getOrNull(2)
    return changed(primaryMuscleId, primary, primaryMuscleIdChangedAt, now) {
        copy(primaryMuscleId = primary, primaryMuscleIdChangedAt = it)
    }.run {
        changed(secondaryMuscleId, secondary, secondaryMuscleIdChangedAt, now) {
            copy(secondaryMuscleId = secondary, secondaryMuscleIdChangedAt = it)
        }
    }.run {
        changed(tertiaryMuscleId, tertiary, tertiaryMuscleIdChangedAt, now) {
            copy(tertiaryMuscleId = tertiary, tertiaryMuscleIdChangedAt = it)
        }
    }
}

internal fun ExerciseEntity.withTrackingType(
    type: TrackingType.Known,
    now: Instant,
) = changed(trackingType, type.code, trackingTypeChangedAt, now) {
    copy(trackingType = type.code, trackingTypeChangedAt = it)
}

internal fun ExerciseEntity.withIcon(
    icon: ExerciseIcon,
    now: Instant,
) = changed(this.icon, icon.code, iconChangedAt, now) { copy(icon = icon.code, iconChangedAt = it) }

internal fun ExerciseEntity.withCooldown(
    seconds: Int,
    now: Instant,
): ExerciseEntity {
    require(seconds in COOLDOWN_SECONDS)
    val next = seconds.toDouble()
    return changed(cooldownSeconds, next, cooldownSecondsChangedAt, now) {
        copy(cooldownSeconds = next, cooldownSecondsChangedAt = it)
    }
}

internal fun ExerciseEntity.withAlternateNames(
    names: List<String>,
    now: Instant,
): ExerciseEntity {
    val joined = names.joined()
    return changed(alsoKnownAs, joined, alsoKnownAsChangedAt, now) {
        copy(alsoKnownAs = joined, alsoKnownAsChangedAt = it)
    }
}

internal fun ExerciseEntity.withArchived(
    archived: Boolean,
    now: Instant,
) = changed(this.archived, archived, archivedChangedAt, now) { copy(archived = archived, archivedChangedAt = it) }

private fun <T> ExerciseEntity.changed(
    previous: T,
    next: T,
    previousChangedAt: Instant,
    now: Instant,
    apply: ExerciseEntity.(Instant) -> ExerciseEntity,
): ExerciseEntity {
    val change = changeField(metadata(), previous, next, previousChangedAt, now) ?: return this
    return apply(change.changedAt)
        .copy(updatedAt = change.metadata.updatedAt, localRevision = change.metadata.localRevision)
}

private fun List<String>.joined(): String? = joinToString(ALTERNATE_NAMES_SEPARATOR).ifEmpty { null }
