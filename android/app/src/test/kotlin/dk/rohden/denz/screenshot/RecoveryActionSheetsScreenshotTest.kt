package dk.rohden.denz.screenshot

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.recovery.ui.CONFLICT_LIST_SHEET_TAG
import dk.rohden.denz.recovery.ui.ConflictListSheet
import dk.rohden.denz.recovery.ui.MOVE_DAY_SHEET_TAG
import dk.rohden.denz.recovery.ui.MoveDayPosition
import dk.rohden.denz.recovery.ui.MoveDaySheet
import dk.rohden.denz.recovery.ui.MoveDaySheetState
import dk.rohden.denz.recovery.ui.REFUSAL_SHEET_TAG
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryWarningRow
import dk.rohden.denz.recovery.ui.RefusalSheet
import dk.rohden.denz.recovery.ui.RefusalUiState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class RecoveryActionSheetsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun conflictListSheetCapturesDeterministicallyAtEveryMatrixScale() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    ConflictListSheet(
                        warnings = listOf(warning("push", "Push"), warning("pull", "Pull")),
                        onDismiss = {},
                    )
                }
            }
        }
        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("Recovery warnings").assertIsDisplayed()
        rule.onNodeWithText("Push · Day 2 · Upper").assertIsDisplayed()
        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).checkAccessibility()
        assertDeterministicCapture()
        rule.captureMatrixScreenshot("RecoveryConflictListSheet", case)
    }

    @Test
    fun refusalSheetCapturesNotSavedAndItsReasonAtEveryMatrixScale() {
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    RefusalSheet(
                        state = RefusalUiState(1, conflict(), RecoveryMode.REFUSE),
                        onDismiss = {},
                        onChangeRecovery = {},
                        onRecoveryModeSelect = { _, _ -> },
                    )
                }
            }
        }
        rule.onNodeWithTag(REFUSAL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("Not saved").assertIsDisplayed()
        rule
            .onNodeWithText(
                "Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.",
            ).assertIsDisplayed()
        rule.onNodeWithTag(REFUSAL_SHEET_TAG).checkAccessibility()
        assertDeterministicCapture()
        rule.captureMatrixScreenshot("RecoveryRefusalSheet", case)
    }

    @Test
    fun unavailableMoveDayPositionIsVisibleAndDisabledAtEveryMatrixScale() {
        rule.setContent {
            MatrixHost {
                MoveDaySheet(
                    state =
                        MoveDaySheetState(
                            calculationId = 2,
                            dayId = "day-2",
                            dayNumber = 2,
                            positions =
                                listOf(
                                    MoveDayPosition(
                                        1,
                                        listOf("day-2", "day-1"),
                                        clearsConflict = true,
                                        unavailable = true,
                                    ),
                                    MoveDayPosition(2, listOf("day-1", "day-2"), clearsConflict = false),
                                ),
                        ),
                    onDismiss = {},
                )
            }
        }
        rule.onNodeWithTag(MOVE_DAY_SHEET_TAG).assertIsDisplayed()
        rule
            .onNode(hasContentDescription("Move to Day 1, Unavailable: would add a new conflict"))
            .assertIsDisplayed()
            .assertIsNotEnabled()
        rule.onNodeWithTag(MOVE_DAY_SHEET_TAG).checkAccessibility()
        assertDeterministicCapture()
        rule.captureMatrixScreenshot("RecoveryMoveDaySheet", case)
    }

    private fun assertDeterministicCapture() {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        val first = rule.onRoot().captureToImage().toPixelMap()
        val second = rule.onRoot().captureToImage().toPixelMap()
        assertThat(first.width to first.height).isEqualTo(second.width to second.height)
        val firstPixels =
            IntArray(first.width * first.height) { index -> first[index % first.width, index / first.width].toArgb() }
        val secondPixels =
            IntArray(
                second.width * second.height,
            ) { index -> second[index % second.width, index / second.width].toArgb() }
        assertThat(firstPixels.contentEquals(secondPixels)).isEqualTo(true)
    }

    private fun warning(
        id: String,
        name: String,
    ) = RecoveryWarningRow(
        sessionId = id,
        sessionName = name,
        sessionNumber = 1,
        dayNumber = 2,
        phaseId = "phase",
        phaseName = "Upper",
        phaseNumber = 1,
        conflicts = listOf(conflict().copy(laterSessionId = id, laterSessionName = name)),
    )

    private fun conflict() =
        RecoveryConflictDetail(
            muscleId = "chest",
            muscleName = "Chest",
            earlierSessionId = "upper",
            earlierSessionName = "Upper",
            earlierSessionNumber = 1,
            earlierDayNumber = 1,
            earlierPhaseName = "Upper",
            earlierPhaseNumber = 1,
            laterSessionId = "push",
            laterSessionName = "Push",
            laterSessionNumber = 1,
            laterDayId = "day-2",
            laterDayNumber = 2,
            laterPhaseId = "phase",
            laterPhaseName = "Upper",
            laterPhaseNumber = 1,
            laterPhaseDayCount = 3,
            elapsedHours = 24,
            requiredHours = 48,
            previousRepetition = false,
            previousPhase = false,
        )

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
