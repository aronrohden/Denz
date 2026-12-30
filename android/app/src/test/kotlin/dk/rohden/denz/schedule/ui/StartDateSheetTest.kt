package dk.rohden.denz.schedule.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class StartDateSheetTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun choosingTomorrowConfirmsThatDate() {
        val today = LocalDate.of(2026, 12, 30)
        var confirmed: LocalDate? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartDateSheet(today, onConfirm = { confirmed = it }, onDismiss = {})
                }
            }
        }

        rule.onNodeWithText(string(R.string.schedule_start_tomorrow)).performClick()
        rule.onNodeWithText(string(R.string.schedule_start_confirm)).performClick()

        rule.runOnIdle { assertThat(confirmed).isEqualTo(today.plusDays(1)) }
    }

    @Test
    fun todayIsPreselectedUntilTheUserChoosesAnotherDate() {
        val today = LocalDate.of(2026, 12, 30)
        var confirmed: LocalDate? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartDateSheet(today, onConfirm = { confirmed = it }, onDismiss = {})
                }
            }
        }

        rule.onNodeWithText(string(R.string.schedule_start_confirm)).performClick()

        rule.runOnIdle { assertThat(confirmed).isEqualTo(today) }
    }

    @Test
    fun choosingNextMondayConfirmsThatDate() {
        val today = LocalDate.of(2026, 12, 30)
        var confirmed: LocalDate? = null
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartDateSheet(today, onConfirm = { confirmed = it }, onDismiss = {})
                }
            }
        }

        rule.onNodeWithText(string(R.string.schedule_start_pick_date)).performClick()
        rule.onNodeWithContentDescription("Change to next month").performClick()
        val verticalScroll =
            hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
        rule.onNode(verticalScroll).performTouchInput { swipeUp() }
        rule
            .onNodeWithText("Monday, January 4, 2027")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
            .assertIsSelected()
        rule.onNodeWithText(string(R.string.schedule_use_selected_date)).performScrollTo().performClick()
        rule.onNodeWithText(string(R.string.schedule_start_confirm)).performScrollTo().performClick()

        rule.runOnIdle { assertThat(confirmed).isEqualTo(LocalDate.of(2027, 1, 4)) }
    }

    @Test
    fun dismissingTheSheetDoesNotConfirmAStart() {
        var confirmed = false
        var dismissed = false
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    StartDateSheet(
                        today = LocalDate.of(2026, 12, 30),
                        onConfirm = { confirmed = true },
                        onDismiss = { dismissed = true },
                    )
                }
            }
        }

        Espresso.pressBack()

        rule.runOnIdle {
            assertThat(confirmed).isFalse()
            assertThat(dismissed).isTrue()
        }
    }

    @Test
    fun datePickerDoesNotEnableDatesBeforeToday() {
        val today = LocalDate.of(2026, 12, 30)
        val selectable = selectableStartDates(today)

        assertThat(selectable.isSelectableDate((today.minusDays(1).toEpochDay()) * MILLIS_PER_DAY)).isFalse()
        assertThat(selectable.isSelectableDate(today.toEpochDay() * MILLIS_PER_DAY)).isTrue()
        assertThat(selectable.isSelectableDate(today.plusDays(1).toEpochDay() * MILLIS_PER_DAY)).isTrue()
        assertThat(selectable.isSelectableYear(today.year - 1)).isFalse()
        assertThat(selectable.isSelectableYear(today.year)).isTrue()
    }

    private companion object {
        const val MILLIS_PER_DAY = 86_400_000L
    }
}
