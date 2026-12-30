package dk.rohden.denz.calendar.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.program.BlockSummary
import dk.rohden.denz.domain.recovery.RecoveryWarningDirection
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.StartAheadChoice
import dk.rohden.denz.exercises.ui.ExerciseTitle
import dk.rohden.denz.programs.ui.ReadOnlyBlockSummaryLine
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.schedule.ui.StartAheadSessionModel
import dk.rohden.denz.schedule.ui.StartAheadSheet
import dk.rohden.denz.schedule.ui.StartAheadSheetModel
import dk.rohden.denz.testing.string
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime

@RunWith(RobolectricTestRunner::class)
class SessionPreviewScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun previewIsReadOnlyOffersScheduleActionsAndReportsRecovery() {
        var started = false
        var pushed = false
        val state = readOnlyPreviewState()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    SessionPreviewScreen(
                        state = state,
                        contentPadding = PaddingValues(),
                        onNavigateUp = {},
                        onOpenInProgram = {},
                        onStart = { started = true },
                        onPush = { pushed = true },
                        onSkip = {},
                        onScopeSelect = {},
                        onScopeDismiss = {},
                        onStartAhead = {},
                        onStartAheadDismiss = {},
                        onUndo = {},
                        onUndoDismiss = {},
                        blockTitleContent = { ExerciseTitle(it) },
                        blockSummaryContent = { ReadOnlyBlockSummaryLine(it) },
                    )
                }
            }
        }

        rule.onNodeWithTag("session_preview_screen").assertIsDisplayed()
        rule.onNodeWithText("Strength").assertIsDisplayed()
        rule.onNodeWithText("Legs").assertIsDisplayed()
        rule.onNodeWithContentDescription("Barbell Bench press").assertIsDisplayed().assertHasNoClickAction()
        rule.onNodeWithText(string(R.string.schedule_start_early)).assertIsDisplayed().performClick()

        rule.onNodeWithContentDescription("Push").assertIsDisplayed().performClick()
        rule.onNodeWithContentDescription("Skip").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.recovery_pill_text, "Chest", 24, 48)).assertIsDisplayed()
        rule.runOnIdle {
            assertEquals(true, started)
            assertEquals(true, pushed)
        }
    }

    @Test
    fun todaysPreviewOffersStartInsteadOfStartEarly() {
        var started = false
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    SessionPreviewScreen(
                        state = readOnlyPreviewState().copy(isFuture = false),
                        contentPadding = PaddingValues(),
                        onNavigateUp = {},
                        onOpenInProgram = {},
                        onStart = { started = true },
                        onPush = {},
                        onSkip = {},
                        onScopeSelect = {},
                        onScopeDismiss = {},
                        onStartAhead = {},
                        onStartAheadDismiss = {},
                        onUndo = {},
                        onUndoDismiss = {},
                        blockTitleContent = { ExerciseTitle(it) },
                        blockSummaryContent = { ReadOnlyBlockSummaryLine(it) },
                    )
                }
            }
        }

        rule.onNodeWithText(string(R.string.program_start)).assertIsDisplayed().performClick()
        rule.onNodeWithText(string(R.string.schedule_start_early)).assertDoesNotExist()
        rule.runOnIdle { assertEquals(true, started) }
    }

    private fun readOnlyPreviewState() =
        SessionPreviewUiState(
            loaded = true,
            occurrence = null,
            programId = "strength",
            programName = "Strength",
            sessionName = "Legs",
            phaseName = "Base",
            dayNumber = 3,
            dayCount = 5,
            date = LocalDate.of(2027, 1, 6),
            timeOfDayMinutes = 8 * 60,
            estimateMinutes = 42,
            blocks =
                listOf(
                    SessionPreviewBlock(
                        id = "press",
                        name = ExerciseName("Barbell", "Bench press", "Barbell Bench press"),
                        summary = BlockSummary(sets = 3, differ = false, warmups = 1, reps = "8"),
                    ),
                ),
            canStart = true,
            isFuture = true,
            canPush = true,
            canSkip = true,
            recoveryWarning = previewRecoveryWarning(),
        )

    private fun previewRecoveryWarning() =
        RecoveryPillModel(
            muscleName = "Chest",
            elapsedHours = 24,
            requiredHours = 48,
            furtherGroups = 0,
            conflicts =
                listOf(
                    RecoveryConflictDetail(
                        muscleId = "chest",
                        muscleName = "Chest",
                        earlierSessionId = "previous",
                        earlierSessionName = "Upper body",
                        earlierSessionNumber = 1,
                        earlierDayNumber = 1,
                        earlierPhaseName = "Base",
                        earlierPhaseNumber = 1,
                        laterSessionId = "legs",
                        laterSessionName = "Legs",
                        laterSessionNumber = 1,
                        laterDayId = "legs-day",
                        laterDayNumber = 3,
                        laterPhaseId = "base",
                        laterPhaseName = "Base",
                        laterPhaseNumber = 1,
                        laterPhaseDayCount = 5,
                        elapsedHours = 24,
                        requiredHours = 48,
                        previousRepetition = false,
                        previousPhase = false,
                        direction = RecoveryWarningDirection.BEFORE,
                    ),
                ),
        )

    @Test
    fun startAheadSheetKeepsMovePreselectedAndReturnsTheSkipChoice() {
        var choice: StartAheadChoice? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartAheadSheet(
                        model =
                            StartAheadSheetModel(
                                targetName = "Legs",
                                skippedOver = listOf(StartAheadSessionModel("Pull", LocalDate.of(2027, 1, 4))),
                            ),
                        onStart = { choice = it },
                        onDismiss = {},
                    )
                }
            }
        }

        rule.onNodeWithText(string(R.string.schedule_start_ahead_title, "Legs")).assertIsDisplayed()
        rule.onNodeWithTag("schedule_start_ahead_move_option").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithTag("schedule_start_ahead_skip_option").performClick().assertIsSelected()
        rule.onNodeWithText(string(R.string.schedule_start_early)).performClick()

        rule.runOnIdle { assertEquals(StartAheadChoice.SKIP_SKIPPED_OVER, choice) }
    }
}
