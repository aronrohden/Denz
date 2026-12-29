package dk.rohden.denz.programs.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.DETAIL_SHEET_TAG
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.RegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.recovery.ui.RecoveryConflictDetail
import dk.rohden.denz.recovery.ui.RecoveryPillModel
import dk.rohden.denz.recovery.ui.RecoveryWarningPill
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class RecoveryPillDetailScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun onePhaseProgramNamesTheSessionWithoutRepeatingItsPhaseLabel() {
        val onePhaseConflict = conflict().copy(earlierPhaseName = "Base", earlierSessionName = "Upper")
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(onePhaseConflict)),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule
            .onNodeWithText("Chest was trained in Day 1 · Upper 24 hours earlier and needs 48 hours.")
            .assertIsDisplayed()
        rule.onNodeWithText("Base", substring = true).assertDoesNotExist()
    }

    @Test
    fun crossProgramTimeUsesTheRegionalTimePattern() {
        val regional =
            RegionalSettings.resolve(
                locale = Locale.US,
                is24Hour = false,
                zone = ZoneId.of("America/Los_Angeles"),
            )
        val crossProgram =
            conflict().copy(
                crossProgram = true,
                otherProgramName = "Run plan",
                otherSessionName = "Intervals",
                otherDate = LocalDate.of(2026, 12, 22),
                otherTime = LocalTime.of(7, 0),
            )
        rule.setContent {
            DenzTheme {
                CompositionLocalProvider(LocalRegionalSettings provides regional) {
                    RecoveryWarningPill(
                        RecoveryPillModel("Chest", 24, 48, 0, listOf(crossProgram)),
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()

        rule
            .onNodeWithText(
                "Chest was planned in Run plan · Intervals on Tuesday at 7:00 AM, 24 hours earlier and needs 48 hours.",
            ).assertIsDisplayed()
    }

    @Test
    fun oneConflictWithLongReasonOpensSheetWithFullReasonAndReachableActions() {
        val longSessionName =
            "Upper-body session with a deliberately long name so the full recovery reason exceeds the shared tooltip limit"
        val fullReason = "Chest was trained in Day 1 · $longSessionName 24 hours earlier and needs 48 hours."
        assertThat(fullReason.length > 120).isEqualTo(true)

        val model = RecoveryPillModel("Chest", 24, 48, 0, listOf(conflict().copy(earlierSessionName = longSessionName)))
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    RecoveryWarningPill(
                        model,
                        onMoveDay = {},
                        onSwapExercise = {},
                        onChangeRecovery = {},
                    )
                }
            }
        }

        rule.onNodeWithText("Chest 24h/48h").performClick()
        rule.onNodeWithTag(DETAIL_SHEET_TAG).assertIsDisplayed()
        rule.onNodeWithText(fullReason).assertIsDisplayed()

        rule.onNodeWithTag(DETAIL_SHEET_TAG).performTouchInput { swipeUp() }
        listOf("Move day", "Swap exercise", "Change recovery").forEach { action ->
            rule.onNodeWithText(action).assertIsDisplayed()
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
