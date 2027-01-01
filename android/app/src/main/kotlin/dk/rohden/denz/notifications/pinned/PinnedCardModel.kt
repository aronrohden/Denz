package dk.rohden.denz.notifications.pinned

import dk.rohden.denz.domain.workout.ExerciseStatus
import java.time.Instant

/** What the pinned session card says. */
data class PinnedCardModel(
    val workoutId: String,
    val title: String,
    /** The current set, which during a rest is the next one. Null once nothing is pending. */
    val set: CardSet?,
    /** The running rest, or null outside one. */
    val rest: CardRest?,
    val counts: ExerciseCounts,
    /** One per exercise, unless there are more than a progress bar can hold. */
    val segments: List<CardSegment>,
    /** The segment of the current exercise. */
    val currentSegment: Int?,
    val resolvedSets: Int,
    val totalSets: Int,
    val startedAt: Instant,
    val actions: CardActions,
)

data class CardSet(
    val setId: String,
    val entryId: String,
    /** Null when the exercise is gone. */
    val exerciseName: String?,
    /** The number among the working sets; null for a warm-up. */
    val number: Int?,
    val workingSets: Int,
)

data class CardRest(
    val timerId: String,
    val endsAt: Instant,
)

data class ExerciseCounts(
    val completed: Int,
    val skipped: Int,
    val total: Int,
)

/** [length] is the number of sets. */
data class CardSegment(
    val length: Int,
    val status: ExerciseStatus,
)

/** What can be done from the card. */
data class CardActions(
    /** Only when every value the current set needs can be prefilled. */
    val setDone: Boolean,
    val skip: CardSkip?,
)

enum class CardSkip { SET, REST }
