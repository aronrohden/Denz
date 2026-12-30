package dk.rohden.denz.programs.ui

import android.content.Context
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.schedule.PhaseActionAvailability
import dk.rohden.denz.domain.schedule.SchedulePhaseAction
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProgramSchedulingScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private fun plural(
        id: Int,
        quantity: Int,
    ) = ApplicationProvider.getApplicationContext<Context>().resources.getQuantityString(id, quantity, quantity)

    @Test
    fun phaseHeaderOffersOnlyAvailableScheduleActionsAndDispatchesTheChosenAction() {
        val selected = mutableListOf<Pair<String, SchedulePhaseAction>>()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        uiState =
                            ProgramUiState(
                                loaded = true,
                                title = "Strength",
                                programId = "strength",
                                items = listOf(header("base", "Base", open = false, canEnd = true, canRepeat = true)),
                            ),
                        onNavigateUp = {},
                        callbacks =
                            ProgramCallbacks(
                                phases = PhaseCallbacks(onScheduleAction = { id, action -> selected += id to action }),
                            ),
                        todayInZone = { LocalDate.of(2027, 1, 4) },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription(string(R.string.item_actions, "Base")).performClick()

        rule.onNodeWithText(string(R.string.program_end_phase)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_skip_phase)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.program_repeat_phase)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_repeat_phase)).performClick()

        assertThat(selected).containsExactly("base" to SchedulePhaseAction.REPEAT)
    }

    @Test
    fun aSinglePhaseProgramOffersScheduleActionsInTheTopBarOverflow() {
        val selected = mutableListOf<Pair<String, SchedulePhaseAction>>()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        uiState =
                            ProgramUiState(
                                loaded = true,
                                title = "Running",
                                programId = "running",
                                singlePhaseId = "run-phase",
                                schedule =
                                    ProgramScheduleUiState(
                                        actionsByPhase =
                                            mapOf(
                                                "run-phase" to
                                                    PhaseActionAvailability(
                                                        canEnd = true,
                                                        canRepeat = false,
                                                    ),
                                            ),
                                    ),
                            ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(onScheduleAction = { id, action -> selected += id to action }),
                        todayInZone = { LocalDate.of(2027, 1, 4) },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.program_end_phase)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.program_skip_phase)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.program_repeat_phase)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.program_end_phase)).performClick()

        assertThat(selected).containsExactly("run-phase" to SchedulePhaseAction.END)
    }

    @Test
    fun anUnstartedPhaseOffersSkipAndDispatchesIt() {
        val selected = mutableListOf<Pair<String, SchedulePhaseAction>>()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        uiState =
                            ProgramUiState(
                                loaded = true,
                                title = "Strength",
                                programId = "strength",
                                items =
                                    listOf(
                                        header("build", "Build", open = false, canSkip = true, canRepeat = true),
                                    ),
                            ),
                        onNavigateUp = {},
                        callbacks =
                            ProgramCallbacks(
                                phases = PhaseCallbacks(onScheduleAction = { id, action -> selected += id to action }),
                            ),
                        todayInZone = { LocalDate.of(2027, 1, 4) },
                    )
                }
            }
        }

        rule.onNodeWithContentDescription(string(R.string.item_actions, "Build")).performClick()
        rule.onNodeWithText(string(R.string.program_end_phase)).assertDoesNotExist()
        rule.onNodeWithText(string(R.string.program_skip_phase)).assertIsDisplayed().performClick()

        assertThat(selected).containsExactly("build" to SchedulePhaseAction.SKIP)
    }

    @Test
    fun theTimelineAndFoldStateUseTheProjectedCurrentPhase() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    ProgramScreen(
                        uiState =
                            ProgramUiState(
                                loaded = true,
                                title = "Strength",
                                timeline =
                                    listOf(
                                        TimelinePhase("base", 1, "Base", PhaseLength.Once, 7, 0, current = false),
                                        TimelinePhase("peak", 2, "Peak", PhaseLength.Once, 7, 0, current = true),
                                    ),
                                items =
                                    listOf(
                                        header("base", "Base", open = false),
                                        header("peak", "Peak", open = true),
                                    ),
                            ),
                        onNavigateUp = {},
                        callbacks = ProgramCallbacks(),
                        todayInZone = { LocalDate.of(2027, 1, 4) },
                    )
                }
            }
        }

        rule
            .onNode(
                isHeading() and hasStateDescription(string(R.string.program_phase_open)) and
                    androidx.compose.ui.test
                        .hasText("Peak"),
            ).assertIsDisplayed()
        val descriptions =
            rule.onNodeWithTag(TIMELINE_TAG).fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        val onceForSevenDays =
            string(R.string.program_joined, string(R.string.program_length_once), plural(R.plurals.program_days, 7))
        assertThat(descriptions.single()).isEqualTo(
            "${string(R.string.program_timeline_phase, "Base", onceForSevenDays)}. " +
                string(R.string.program_timeline_current, "Peak", onceForSevenDays),
        )
    }

    private fun header(
        id: String,
        name: String,
        open: Boolean,
        canEnd: Boolean = false,
        canSkip: Boolean = false,
        canRepeat: Boolean = false,
    ) = ProgramItem.PhaseHeader(
        key = id,
        number = if (id == "base") 1 else 2,
        name = name,
        length = PhaseLength.Once,
        days = 7,
        trainingDays = 7,
        gapDays = 0,
        open = open,
        canMoveUp = false,
        canMoveDown = false,
        canDuplicate = false,
        canDelete = false,
        canEnd = canEnd,
        canSkip = canSkip,
        canRepeat = canRepeat,
    )
}
