package dk.rohden.denz.navigation

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.DenzApplication
import dk.rohden.denz.MainActivity
import dk.rohden.denz.R
import dk.rohden.denz.exercises.ui.EXERCISES_LIST_TAG
import dk.rohden.denz.testing.BRAND_DARK_SURFACE
import dk.rohden.denz.testing.SCROLLED_ROW
import dk.rohden.denz.testing.renderedRootColor
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.string
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ActivityRecreationTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun recreateActivity() {
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
    }

    private fun openSettingsOnProfile() {
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_settings)).performClick()
    }

    @Test
    fun rotationKeepsSettingsOpenAndBackStillReturnsToProfile() {
        openSettingsOnProfile()

        RuntimeEnvironment.setQualifiers("w891dp-h411dp-land")
        recreateActivity()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun switchingToTheDarkThemeKeepsSettingsOpenAndRepaintsOnTheDarkSurface() {
        openSettingsOnProfile()

        RuntimeEnvironment.setQualifiers("night")
        recreateActivity()

        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        assertThat(rule.renderedRootColor()).isEqualTo(BRAND_DARK_SURFACE)
        rule.navigationItem(R.string.profile_title).assertIsSelected()
    }

    @Test
    fun changingTheFontScaleKeepsSettingsOpen() {
        openSettingsOnProfile()

        RuntimeEnvironment.setFontScale(LARGE_FONT_SCALE)
        recreateActivity()

        assertThat(rule.activity.resources.configuration.fontScale).isEqualTo(LARGE_FONT_SCALE)
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
    }

    @Test
    fun changingTheLocaleKeepsSettingsOpen() {
        openSettingsOnProfile()

        RuntimeEnvironment.setQualifiers("+da")
        recreateActivity()

        assertThat(
            rule.activity.resources.configuration.locales[0]
                .language,
        ).isEqualTo("da")
        rule.screenTitle(R.string.settings_title).assertIsDisplayed()
        rule.navigationItem(R.string.profile_title).assertIsSelected()
    }

    @Test
    fun rotationKeepsTheSelectedPlanTab() {
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_programs).performClick()

        RuntimeEnvironment.setQualifiers("w891dp-h411dp-land")
        recreateActivity()

        rule.planTab(R.string.plan_tab_programs).assertIsSelected()
        rule.onNodeWithText(string(R.string.program_new)).assertIsDisplayed()
    }

    @Test
    fun rotationKeepsTheExerciseSearchAndFilters() {
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_exercises).performClick()
        rule
            .onNode(hasSetTextAction() and hasText(string(R.string.exercise_search_label)))
            .performTextReplacement("press")
        rule.onNodeWithText(string(R.string.exercise_filter_archived)).performScrollTo().performClick()

        RuntimeEnvironment.setQualifiers("w891dp-h411dp-land")
        recreateActivity()

        rule.onNode(hasSetTextAction() and hasText("press")).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.exercise_filter_archived)).assertIsSelected()
    }

    @Test
    fun recreationKeepsPlansScrollPosition() {
        // The preferences store is one per JVM, so an earlier test can leave the mark that the default content is in,
        // and then this test's empty database gets no exercises to scroll.
        runBlocking {
            ApplicationProvider.getApplicationContext<DenzApplication>().defaultContentImporter.importAgain()
        }
        rule.navigationItem(R.string.plan_title).performClick()
        rule.planTab(R.string.plan_tab_exercises).performClick()
        rule.waitUntil(TIMEOUT_MILLIS) { exerciseRows().size > 1 }
        val firstRow = exerciseRows().first()
        rule.onNodeWithTag(EXERCISES_LIST_TAG).performScrollToIndex(SCROLLED_ROW)
        rule.waitForIdle()
        val scrolledRow = exerciseRows().first()

        RuntimeEnvironment.setQualifiers("w891dp-h411dp-land")
        recreateActivity()

        rule.waitUntil(TIMEOUT_MILLIS) { exerciseRows().isNotEmpty() }
        rule.onNodeWithText(scrolledRow).assertIsDisplayed()
        rule.onNodeWithText(firstRow).assertDoesNotExist()
    }

    /** The first text of each exercise row that is composed. */
    private fun exerciseRows(): List<String> =
        rule
            .onAllNodes(hasAnyAncestor(hasTestTag(EXERCISES_LIST_TAG)) and hasClickAction())
            .fetchSemanticsNodes()
            .mapNotNull {
                it.config
                    .getOrNull(SemanticsProperties.Text)
                    ?.firstOrNull()
                    ?.text
            }
}

private const val LARGE_FONT_SCALE = 2.0f
private const val TIMEOUT_MILLIS = 10_000L
