package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.MissedPromptModel
import java.util.Locale

/** How the region writes a card's date and time. */
data class HomeFormats(
    val locale: Locale,
    /** A date with its weekday. */
    val datePattern: String,
    val timePattern: String,
)

sealed interface CardDate {
    data object Today : CardDate

    data object Tomorrow : CardDate

    data class On(
        val text: String,
    ) : CardDate
}

sealed interface CardLength {
    /** The session has not been read yet, or none of its exercises has a set. */
    data object Unknown : CardLength

    data object NoExercises : CardLength

    data class Minutes(
        val minutes: Int,
    ) : CardLength
}

/** What the card offers to do with its session. */
enum class CardAction {
    START,
    START_EARLY,
}

/** How a session of today that no longer offers a start went. */
enum class CardStatus {
    DONE,
    SKIPPED,
    IN_PROGRESS,
}

/** Where the session is in its program. */
data class CardPosition(
    val programName: String,
    /** Null when unnamed, or when the program has only one phase. */
    val phaseName: String?,
    val phaseNumber: Int,
    val phaseCount: Int,
    val dayNumber: Int,
    val dayCount: Int,
)

/** A planned session as a card on Home shows it. */
@Immutable
data class WorkoutCardModel(
    val key: String,
    val occurrence: OccurrenceKey,
    /** Null when unnamed, then shown from [sessionNumber]. */
    val sessionName: String?,
    val sessionNumber: Int,
    val date: CardDate,
    val time: String?,
    val length: CardLength,
    /** Null until the session and its exercises have been read. */
    val targets: CardTargets?,
    val position: CardPosition,
    val action: CardAction?,
    val status: CardStatus?,
    /** Set when the card opens the log of a workout instead of the session's preview. */
    val logId: String?,
    val recoveryWarning: RecoveryPillModel?,
    /** Set on the next workout card only. */
    val missedPrompts: List<MissedPromptModel> = emptyList(),
)
