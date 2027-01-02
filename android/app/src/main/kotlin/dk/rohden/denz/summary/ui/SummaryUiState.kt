package dk.rohden.denz.summary.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.data.summary.SessionAchievement
import dk.rohden.denz.data.summary.SessionGoalProgress
import dk.rohden.denz.domain.comparison.Comparison
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.domain.records.RecordValue
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.domain.workout.Volume
import dk.rohden.denz.records.ui.ShownRecord

/** A new record with what there was to beat before the workout. */
@Immutable
data class SummaryRecord(
    val record: ShownRecord,
    val previous: RecordValue,
)

/** The new records of one exercise and option. */
@Immutable
data class SummaryVictory(
    val id: String,
    /** Null when the exercise is gone. */
    val name: String?,
    val convention: WeightConvention,
    val records: List<SummaryRecord>,
)

@Immutable
data class SummaryUiState(
    val loaded: Boolean = false,
    val discarded: Boolean = false,
    /** It is the workout this device runs again, which is shown on the workout screen. */
    val activeId: String? = null,
    val name: String = "",
    /** Set while the note of an auto-finish is to be reviewed. */
    val skippedByAutoFinish: Int? = null,
    val victories: List<SummaryVictory> = emptyList(),
    val achievements: List<SessionAchievement> = emptyList(),
    val goals: List<SessionGoalProgress> = emptyList(),
    /** Set while the records are being worked out again for long enough to tell. */
    val updatingRecords: Int? = null,
    val stats: SessionStats = SessionStats(),
    /** Null when nothing was lifted. */
    val volume: Volume? = null,
    val volumeComparison: Comparison? = null,
    /** Null when no distance was covered. */
    val distanceM: Double? = null,
    val distanceComparison: Comparison? = null,
    val units: UnitDefaults = UnitDefaults(WeightUnit.KG, DistanceUnit.KM),
    val bodyCardDue: Boolean = false,
    /** The victories are still to be celebrated. */
    val celebrate: Boolean = false,
    val setDoneHaptics: Boolean = false,
)
