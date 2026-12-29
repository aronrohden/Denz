package dk.rohden.denz.schedule.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SlotKey
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}
