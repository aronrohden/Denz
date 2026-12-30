package dk.rohden.denz.schedule.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import dk.rohden.denz.designsystem.LocalRegionalSettings
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.schedule.StartAheadChoice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class MissedPromptTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun promptDelegatesEachAvailableActionWithoutOwningState() {
        val occurrence = OccurrenceKey("run-strength", SlotKey("base", 0, "day-one"), "push")
        val actions = mutableListOf<String>()
        rule.setContent {
            DenzTheme {
                MissedPrompt(
                    model =
                        MissedPromptModel(
                            programId = "strength",
                            programName = "Strength",
                            missedCount = 2,
                            earliestDate = LocalDate.of(2027, 1, 3),
                            pushOccurrence = occurrence,
                            pushScopes = listOf(ScheduleScope.SESSION, ScheduleScope.DAY),
                        ),
                    onPush = { programId, selected -> actions += "push:$programId:${selected.sessionId}" },
                    onSkip = { actions += "skip:$it" },
                    onPickUpTheSlack = { actions += "pick-up:$it" },
                )
            }
        }

        rule.onNodeWithText("2 Strength sessions were missed").assertIsDisplayed()
        rule.onNodeWithText("Push").performClick()
        rule.onNodeWithText("Skip missed sessions").performClick()
        rule.onNodeWithText("Pick up the slack").performClick()

        rule.runOnIdle {
            assertEquals(
                listOf("push:strength:push", "skip:strength", "pick-up:strength"),
                actions,
            )
        }
    }

    @Test
    @Config(qualifiers = "w360dp-h800dp")
    fun everyPromptActionIsFullyVisibleAtTheLargestFontSize() {
        RuntimeEnvironment.setFontScale(2f)
        rule.setContent {
            DenzTheme {
                MissedPrompt(
                    model =
                        MissedPromptModel(
                            programId = "strength",
                            programName = "Strength",
                            missedCount = 2,
                            earliestDate = LocalDate.of(2027, 1, 3),
                            pushOccurrence = OccurrenceKey("run", SlotKey("base", 0, "day-one"), "push"),
                            pushScopes = listOf(ScheduleScope.SESSION),
                        ),
                    onPush = { _, _ -> },
                    onSkip = {},
                    onPickUpTheSlack = {},
                )
            }
        }

        val window = rule.onRoot().getUnclippedBoundsInRoot()
        listOf("Push", "Skip missed sessions", "Pick up the slack").forEach { label ->
            val bounds = rule.onNodeWithText(label).assertIsDisplayed().getUnclippedBoundsInRoot()
            assertTrue("$label is cut off: $bounds", bounds.left >= window.left && bounds.right <= window.right)
        }
    }

    @Test
    @Config(qualifiers = "w640dp-h240dp")
    fun sheetActionsCanBeScrolledToWhenTheyDoNotFit() {
        RuntimeEnvironment.setFontScale(2f)
        var pickedUp = false
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    MissedSessionSheet(
                        programName = "Strength",
                        sessionName = "Push",
                        date = LocalDate.of(2027, 1, 3),
                        canPush = true,
                        onPush = {},
                        onSkip = {},
                        onPickUpTheSlack = { pickedUp = true },
                        onDismiss = {},
                    )
                }
            }
        }

        rule
            .onNodeWithText("Pick up the slack")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        rule.runOnIdle { assertTrue(pickedUp) }
    }

    @Test
    @Config(qualifiers = "w640dp-h200dp")
    fun scopeChoicesCanBeScrolledToWhenTheyDoNotFit() {
        RuntimeEnvironment.setFontScale(2f)
        var selected: ScheduleScope? = null
        rule.setContent {
            DenzTheme {
                PushScopeSheet(
                    scopes = listOf(ScheduleScope.SESSION, ScheduleScope.DAY),
                    onSelect = { selected = it },
                    onDismiss = {},
                )
            }
        }

        rule
            .onNodeWithText("Whole day")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        rule.runOnIdle { assertEquals(ScheduleScope.DAY, selected) }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp")
    fun startAheadActionsCanBeScrolledToWhenManySessionsAreSkippedOver() {
        RuntimeEnvironment.setFontScale(2f)
        var choice: StartAheadChoice? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartAheadSheet(
                        model =
                            StartAheadSheetModel(
                                targetName = "Legs",
                                skippedOver =
                                    (1..30).map {
                                        StartAheadSessionModel("Session $it", LocalDate.of(2027, 1, 3))
                                    },
                            ),
                        onStart = { choice = it },
                        onDismiss = {},
                    )
                }
            }
        }

        rule
            .onNodeWithText("Start early")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        rule.runOnIdle { assertEquals(StartAheadChoice.MOVE_SKIPPED_OVER, choice) }
    }

    @Test
    fun scopeSheetReportsTheSelectedScope() {
        var selected: ScheduleScope? = null
        rule.setContent {
            DenzTheme {
                PushScopeSheet(
                    scopes = listOf(ScheduleScope.SESSION, ScheduleScope.DAY),
                    onSelect = { selected = it },
                    onDismiss = {},
                )
            }
        }

        rule.onNodeWithText("This session").assertIsDisplayed()
        rule.onNodeWithText("Whole day").performClick()

        rule.runOnIdle { assertEquals(ScheduleScope.DAY, selected) }
    }

    @Test
    fun theMissedSessionSheetShowsItsDateInTheRegionalFormat() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    val regional = LocalRegionalSettings.current.copy(datePattern = "d MMMM yyyy")
                    CompositionLocalProvider(LocalRegionalSettings provides regional) {
                        MissedSessionSheet(
                            programName = "Strength",
                            sessionName = "Push",
                            date = LocalDate.of(2027, 1, 3),
                            canPush = true,
                            onPush = {},
                            onSkip = {},
                            onPickUpTheSlack = {},
                            onDismiss = {},
                        )
                    }
                }
            }
        }

        rule.onNodeWithText("3 January 2027").assertIsDisplayed()
        rule.onNodeWithText("2027-01-03").assertDoesNotExist()
    }
}
