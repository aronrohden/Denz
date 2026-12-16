package dk.rohden.denz.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThanOrEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.tapOutsideOpenPopups
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class StatusPillTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun tappingAPillWithAReasonAndOneActionOpensARichTooltipAnchoredToIt() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.Center) {
                    StatusPill(
                        meaning = FitnessMeaning.ProgressOnTrack,
                        icon = DenzIcons.StatusProgress,
                        name = "On track",
                        detail =
                            PillDetail(
                                "Ahead of plan",
                                "Three sessions done this week",
                                listOf(DetailAction("View plan") {}),
                            ),
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("On track").performClick()

        rule.onNodeWithText("Ahead of plan").assertIsDisplayed()
        rule.onNodeWithText("Three sessions done this week").assertIsDisplayed()
        rule.onNodeWithText("View plan").assertIsDisplayed().assertHasClickAction()
        val pill = rule.onNodeWithContentDescription("On track").fetchSemanticsNode().boundsInRoot
        val tooltip = rule.onNodeWithText("Ahead of plan").fetchSemanticsNode().boundsInRoot
        assertThat(tooltip.left).isLessThanOrEqualTo(pill.center.x)
        assertThat(tooltip.right).isGreaterThanOrEqualTo(pill.center.x)
    }

    @Test
    fun tappingAPillWithMoreThanTwoActionsOpensABottomSheetWithTheReasonAndAllActions() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.TopCenter) {
                    StatusPill(
                        meaning = FitnessMeaning.Missed,
                        icon = DenzIcons.StatusMissed,
                        name = "Missed",
                        detail =
                            PillDetail(
                                "Missed session",
                                "Leg day was skipped on Tuesday",
                                listOf(
                                    DetailAction("Reschedule") {},
                                    DetailAction("Skip week") {},
                                    DetailAction("Swap day") {},
                                ),
                            ),
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("Missed").performClick()

        rule.onNodeWithText("Leg day was skipped on Tuesday").assertIsDisplayed()
        listOf("Reschedule", "Skip week", "Swap day").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
        val screenHeight = SCREEN_HEIGHT_DP * rule.density.density
        val reasonTop =
            rule
                .onNodeWithText("Leg day was skipped on Tuesday")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(reasonTop).isGreaterThan(screenHeight / 2)
    }

    @Test
    fun longPressingAPillShowsAPlainTooltipWithItsNameAndNoDetail() {
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.Center) {
                    StatusPill(
                        meaning = FitnessMeaning.PersonalRecord,
                        icon = DenzIcons.StatusRecord,
                        name = "Personal record",
                        detail = PillDetail("New record", "Heaviest squat so far"),
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("Personal record").performTouchInput { longClick() }

        rule.onNodeWithText("Personal record").assertIsDisplayed()
        rule.onNodeWithText("Heaviest squat so far").assertDoesNotExist()
    }

    @Test
    fun pressingBackClosesAnOpenRichTooltipWithoutTriggeringItsAction() {
        var actionTriggered = false
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.Center) {
                    StatusPill(
                        meaning = FitnessMeaning.ProgressOnTrack,
                        icon = DenzIcons.StatusProgress,
                        name = "On track",
                        detail =
                            PillDetail(
                                "Ahead of plan",
                                "Three sessions done",
                                listOf(DetailAction("View plan") { actionTriggered = true }),
                            ),
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("On track").performClick()
        rule.onNodeWithText("Three sessions done").assertIsDisplayed()

        Espresso.pressBack()

        rule.onNodeWithText("Three sessions done").assertDoesNotExist()
        rule.onNodeWithContentDescription("On track").assertIsDisplayed()
        assertThat(actionTriggered).isFalse()
    }

    @Test
    fun pressingBackClosesAnOpenSheetWithoutTriggeringAnyAction() {
        var actionTriggered = false
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.TopCenter) {
                    StatusPill(
                        meaning = FitnessMeaning.Missed,
                        icon = DenzIcons.StatusMissed,
                        name = "Missed",
                        detail = threeActionDetail { actionTriggered = true },
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("Missed").performClick()
        rule.onNodeWithText("Leg day was skipped on Tuesday").assertIsDisplayed()

        Espresso.pressBack()
        rule.waitForIdle()

        rule.onNodeWithText("Leg day was skipped on Tuesday").assertDoesNotExist()
        rule.onNodeWithContentDescription("Missed").assertIsDisplayed()
        assertThat(actionTriggered).isFalse()
    }

    @Test
    fun tappingOutsideAnOpenSheetClosesItAndLeavesTheScreenBeneathUntouched() {
        var beneathClicks = 0
        rule.setContent {
            DenzTheme {
                Box(Modifier.clickable { beneathClicks++ }, contentAlignment = Alignment.TopCenter) {
                    StatusPill(
                        meaning = FitnessMeaning.Missed,
                        icon = DenzIcons.StatusMissed,
                        name = "Missed",
                        detail = threeActionDetail {},
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("Missed").performClick()

        rule.onNode(hasClickAction() and hasContentDescription("Close sheet")).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Leg day was skipped on Tuesday").assertDoesNotExist()
        assertThat(beneathClicks).isEqualTo(0)
    }

    @Test
    fun withTalkBackOnActivatingAPillOpensItsDetailWhoseReasonAndActionsCanBeReached() {
        turnOnTalkBack()
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.Center) {
                    StatusPill(
                        meaning = FitnessMeaning.ProgressOnTrack,
                        icon = DenzIcons.StatusProgress,
                        name = "On track",
                        detail =
                            PillDetail(
                                "Ahead of plan",
                                "Three sessions done",
                                listOf(DetailAction("View plan") {}),
                            ),
                    )
                }
            }
        }

        rule
            .onNode(
                hasContentDescription("On track") and
                    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button),
            ).performSemanticsAction(SemanticsActions.OnClick)

        rule.onNodeWithText("Three sessions done").assertIsDisplayed()
        rule.onNodeWithText("View plan").assertIsDisplayed().assertHasClickAction()
    }

    @Test
    fun aPillWithLongReasonTextOpensABottomSheetEvenWithOneAction() {
        val longReason =
            "A sample reason that runs on for long enough to need more room than a tooltip offers. "
                .repeat(
                    2,
                )
        rule.setContent {
            DenzTheme {
                Box(Modifier.padding(top = 200.dp), contentAlignment = Alignment.TopCenter) {
                    StatusPill(
                        meaning = FitnessMeaning.ProgressOnTrack,
                        icon = DenzIcons.StatusProgress,
                        name = "On track",
                        detail = PillDetail("Ahead of plan", longReason, listOf(DetailAction("View plan") {})),
                        modifier = Modifier.testTag("pill"),
                    )
                }
            }
        }

        rule.onNodeWithContentDescription("On track").performClick()

        val reasonTop =
            rule
                .onNodeWithText(longReason.trim(), substring = true)
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertThat(reasonTop).isGreaterThan(SCREEN_HEIGHT_DP * rule.density.density / 2)
        rule.onNodeWithTag("pill").assertIsDisplayed()
    }

    @Test
    fun tappingOutsideAnOpenRichTooltipClosesItWithoutTriggeringItsActionOrTheScreenBeneath() {
        var actionTriggered = false
        var beneathClicks = 0
        rule.setContent {
            DenzTheme {
                Box(Modifier.clickable { beneathClicks++ }.padding(top = 200.dp), contentAlignment = Alignment.Center) {
                    StatusPill(
                        meaning = FitnessMeaning.ProgressOnTrack,
                        icon = DenzIcons.StatusProgress,
                        name = "On track",
                        detail =
                            PillDetail(
                                "Ahead of plan",
                                "Three sessions done",
                                listOf(DetailAction("View plan") { actionTriggered = true }),
                            ),
                    )
                }
            }
        }
        rule.onNodeWithContentDescription("On track").performClick()
        rule.onNodeWithText("Three sessions done").assertIsDisplayed()

        rule.runOnUiThread { tapOutsideOpenPopups() }
        rule.waitForIdle()

        rule.onNodeWithText("Three sessions done").assertDoesNotExist()
        rule.onNodeWithContentDescription("On track").assertIsDisplayed()
        assertThat(actionTriggered).isFalse()
        assertThat(beneathClicks).isEqualTo(0)
    }

    private fun threeActionDetail(onAction: () -> Unit) =
        PillDetail(
            "Missed session",
            "Leg day was skipped on Tuesday",
            listOf(DetailAction("Reschedule", onAction), DetailAction("Skip week") {}, DetailAction("Swap day") {}),
        )

    private companion object {
        const val SCREEN_HEIGHT_DP = 891
    }
}
