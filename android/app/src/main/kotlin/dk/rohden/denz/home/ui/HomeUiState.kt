package dk.rohden.denz.home.ui

import androidx.compose.runtime.Immutable
import dk.rohden.denz.designsystem.UndoPrompt
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit

enum class SampleStatus {
    OnTrack,
    PersonalRecord,
    GoalAchieved,
    Missed,
}

@Immutable
data class SampleRow(
    val id: Int,
    val statuses: List<SampleStatus>,
)

@Immutable
data class WelcomeUiState(
    val cardVisible: Boolean = false,
    val displayName: String? = null,
    val weightUnit: WeightUnit = WeightUnit.KG,
    val distanceUnit: DistanceUnit = DistanceUnit.KM,
)

@Immutable
data class HomeUiState(
    val rows: List<SampleRow> = SAMPLE_ROWS,
    val undoPrompt: UndoPrompt? = null,
    val welcome: WelcomeUiState = WelcomeUiState(),
)

private val STATUS_CYCLE =
    listOf(
        listOf(SampleStatus.PersonalRecord),
        listOf(SampleStatus.OnTrack, SampleStatus.GoalAchieved),
        listOf(SampleStatus.Missed),
        listOf(SampleStatus.OnTrack, SampleStatus.PersonalRecord, SampleStatus.GoalAchieved, SampleStatus.Missed),
    )

private const val SAMPLE_ROW_COUNT = 15

private val SAMPLE_ROWS =
    (1..SAMPLE_ROW_COUNT).map { SampleRow(id = it, statuses = STATUS_CYCLE[(it - 1) % STATUS_CYCLE.size]) }
