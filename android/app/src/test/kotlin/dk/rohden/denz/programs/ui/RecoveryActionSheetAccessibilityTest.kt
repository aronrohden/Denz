package dk.rohden.denz.programs.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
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
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-w411dp-h891dp")
class RecoveryActionSheetAccessibilityTest {
    @get:Rule
    val rule = createComposeRule()

    @After
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun refusedPositionIsAnnouncedAndCannotBeChosen() {
        var chosen = 0
        rule.setContent {
            DenzTheme {
                MoveDaySheet(
                    MoveDaySheetState(
                        calculationId = 5,
                        dayId = "day-2",
                        dayNumber = 2,
                        positions =
                            listOf(
                                MoveDayPosition(
                                    number = 1,
                                    orderedDayIds = listOf("day-2", "day-1", "day-3"),
                                    clearsConflict = true,
                                    unavailable = true,
                                ),
                            ),
                    ),
                    onDismiss = {},
                    onChoose = { chosen++ },
                )
            }
        }

        rule.onNodeWithTag(MOVE_DAY_SHEET_TAG).assertIsDisplayed()
        val unavailable = hasContentDescription("Move to Day 1, Unavailable: would add a new conflict")
        rule
            .onNode(unavailable)
            .assertIsDisplayed()
            .assertIsNotEnabled()
            .assertHeightIsAtLeast(48.dp)
        rule.onNode(unavailable).performClick()
        rule.runOnIdle { assertThat(chosen).isEqualTo(0) }
    }

    @Test
    fun aRowReachesTheEdgesOfTheSheetSoNoneOfItsLinesAreCutOffAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        val position = MoveDayPosition(1, listOf("day-2", "day-1"), clearsConflict = true, unavailable = true)
        rule.setContent {
            DenzTheme { MoveDaySheet(MoveDaySheetState(5, "day-2", 2, listOf(position)), onDismiss = {}) }
        }

        val sheet = rule.onNodeWithTag(MOVE_DAY_SHEET_TAG).getUnclippedBoundsInRoot()
        val row = rule.onNode(hasContentDescription("Move to Day 1", substring = true)).getUnclippedBoundsInRoot()
        assertThat(row.left to row.right).isEqualTo(sheet.left to sheet.right)
        listOf("Day 1", "Unavailable: would add a new conflict").forEach { line ->
            val text = rule.onNodeWithText(line, useUnmergedTree = true).getUnclippedBoundsInRoot()
            assertThat(text.left - row.left).isEqualTo(24.dp)
        }
    }

    @Test
    fun longConflictListKeepsFarRowsLazyAndScrollsToTheSelectedSession() {
        val warnings =
            (1..40).map { number ->
                val sessionId = "session-$number"
                val name = "Session $number"
                RecoveryWarningRow(
                    sessionId = sessionId,
                    sessionName = name,
                    sessionNumber = number,
                    dayNumber = 2,
                    phaseId = "phase",
                    phaseName = "Upper",
                    phaseNumber = 1,
                    conflicts = listOf(conflict().copy(laterSessionId = sessionId, laterSessionName = name)),
                )
            }
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ConflictListSheet(warnings = warnings, onDismiss = {})
                }
            }
        }

        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("Session 40 · Day 2 · Upper").assertDoesNotExist()
        rule.onNodeWithTag(CONFLICT_LIST_SHEET_TAG).performScrollToNode(hasText("Session 40 · Day 2 · Upper"))
        rule.onNodeWithText("Session 40 · Day 2 · Upper").assertIsDisplayed()
    }

    @Test
    fun refusalSheetExplainsTheConflictAndExposesAccessibleRecoveryActionsAtLargeText() {
        RuntimeEnvironment.setFontScale(2f)
        var dismissed: Long? = null
        var changedMuscle: String? = null
        var selectedMode: RecoveryMode? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RefusalSheet(
                        state = RefusalUiState(7, conflict(), RecoveryMode.REFUSE),
                        onDismiss = { dismissed = it },
                        onChangeRecovery = { changedMuscle = it },
                        onRecoveryModeSelect = { _, mode -> selectedMode = mode },
                    )
                }
            }
        }

        rule.onNodeWithTag(REFUSAL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText("Not saved").assertIsDisplayed()
        rule
            .onNode(
                hasText("Not saved") and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion),
            ).assertExists()
        rule
            .onNodeWithTag(REFUSAL_SHEET_TAG)
            .assertExists()
        rule
            .onNode(
                hasContentDescription(
                    "Not saved. Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.",
                ),
            ).assertExists()
        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule.onNodeWithTag(REFUSAL_SHEET_TAG).performScrollToNode(hasText("Change recovery"))
        rule.onNodeWithText("Change recovery").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule
            .onNodeWithTag(REFUSAL_SHEET_TAG)
            .performScrollToNode(hasContentDescription("Recovery check, Warn", substring = true))
        rule
            .onNode(hasContentDescription("Recovery check, Warn", substring = true))
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.runOnIdle { assertThat(selectedMode).isEqualTo(RecoveryMode.WARN) }
        rule.onNodeWithText("Not saved").assertIsDisplayed()

        rule.onNodeWithTag(REFUSAL_SHEET_TAG).performScrollToNode(hasText("Change recovery"))
        rule.onNodeWithText("Change recovery").performClick()

        rule.runOnIdle {
            assertThat(dismissed).isEqualTo(7)
            assertThat(changedMuscle).isEqualTo("chest")
        }
    }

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
}
