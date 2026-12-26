package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.AppHandles
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

private val DEFAULTS =
    listOf(
        "Close-Grip",
        "Decline",
        "Eccentric",
        "Incline",
        "Neutral-Grip",
        "Paused",
        "Reverse-Grip",
        "Seated",
        "Single-Arm",
        "Single-Leg",
        "Standing",
        "Wide-Grip",
    )

@RunWith(RobolectricTestRunner::class)
class VariationScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MasterDataFixture()

    @Before
    fun seed() = data.seed()

    @After
    fun close() = data.close()

    private fun openList(): AppHandles {
        val app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.plan_manage_variations)).performClick()
        awaitRow("Close-Grip")
        return app
    }

    private fun back(app: AppHandles) = rule.runOnIdle { app.backDispatcher.onBackPressed() }

    private fun awaitRow(name: String) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(name)) }.isSuccess
        }
    }

    private val nameMatcher get() = hasSetTextAction() and hasText(string(R.string.item_name))

    private fun nameField() = rule.onNode(nameMatcher)

    private fun awaitEditor() =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(nameMatcher).fetchSemanticsNodes().isNotEmpty() }

    private fun addVariation() {
        rule.onNodeWithText(string(R.string.variation_add)).performClick()
        awaitEditor()
    }

    // The name is stored a short while after typing stops.
    private fun typeName(name: String) {
        nameField().performTextReplacement(name)
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun own() = data.storedVariations().filter { it.defaultKey == null }.map { it.name }

    @Test
    fun theOverflowOpensTheVariationsByNameWithAPinnedAddAction() {
        openList()

        rule.screenTitle(R.string.variation_list_title).assertIsDisplayed()
        val tops =
            DEFAULTS.take(4).map {
                rule
                    .onNodeWithText(it)
                    .assertIsDisplayed()
                    .getBoundsInRoot()
                    .top.value
            }
        assertThat(tops).isEqualTo(tops.sorted())
        val add = rule.onNodeWithText(string(R.string.variation_add)).assertIsDisplayed()
        assertThat(add.getBoundsInRoot().top.value).isGreaterThan(
            rule
                .onRoot()
                .getBoundsInRoot()
                .bottom.value * 0.6f,
        )
    }

    @Test
    fun firstLaunchOfflineAndSignedOutListsTheDefaultsAndNoStandardOne() {
        openList()

        DEFAULTS.forEach {
            awaitRow(it)
            rule.onNodeWithText(it).assertIsDisplayed()
        }
        assertThat(data.storedVariations().size).isEqualTo(DEFAULTS.size)
        rule.onNodeWithText("Flat").assertDoesNotExist()
        rule.onNodeWithText("Standard").assertDoesNotExist()
    }

    @Test
    fun backFromTheListReturnsToTheExercisesTab() {
        val app = openList()

        back(app)

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.planTab(R.string.plan_tab_exercises).assertIsSelected()
    }

    @Test
    fun anAddedVariationIsStoredWithoutSavingAndAppearsInTheList() {
        val app = openList()
        addVariation()
        rule.screenTitle(R.string.variation_new_title).assertIsDisplayed()

        typeName("Deficit")

        assertThat(checkNotNull(data.variationNamed("Deficit")).syncedRevision).isEqualTo(0L)
        back(app)
        awaitRow("Deficit")
        rule.onNodeWithText("Deficit").assertIsDisplayed()
    }

    @Test
    fun leavingANewVariationWithoutANameStoresNothing() {
        val app = openList()
        addVariation()

        back(app)

        rule.screenTitle(R.string.variation_list_title).assertIsDisplayed()
        data.awaitWrites()
        assertThat(own()).isEmpty()
    }

    @Test
    fun aUsedNameShowsAnInlineErrorAndIsNotStored() {
        openList()
        addVariation()

        typeName("incline ")

        rule.onNodeWithText(string(R.string.item_error_duplicate)).assertIsDisplayed()
        assertThat(own()).isEmpty()
        assertThat(checkNotNull(data.variationNamed("Incline")).localRevision).isEqualTo(1L)
    }

    @Test
    fun theNameOfAnArchivedVariationShowsThatItIsArchived() {
        data.update(checkNotNull(data.variationNamed("Paused")).copy(archived = true))
        openList()
        addVariation()

        typeName("Paused")

        rule.onNodeWithText(string(R.string.variation_error_duplicate_archived)).assertIsDisplayed()
        assertThat(own()).isEmpty()
    }

    @Test
    fun spacesFortyOneCharactersOrALineBreakShowAnInlineErrorAndAreNotStored() {
        openList()
        addVariation()
        val tooLong =
            RuntimeEnvironment.getApplication().resources.getQuantityString(R.plurals.item_error_too_long, 40, 40)

        listOf(
            "   " to string(R.string.item_error_empty),
            "a".repeat(41) to tooLong,
            "Two\nlines" to string(R.string.item_error_invalid_characters),
        ).forEach { (input, error) ->
            typeName(input)

            rule.onNodeWithText(error).assertIsDisplayed()
            assertThat(own(), name = input).isEmpty()
        }
    }

    @Test
    fun atTwiceTheFontSizeAScreenReaderReachesEveryRowFieldAndAction() {
        RuntimeEnvironment.setFontScale(2f)
        turnOnTalkBack()
        val app = openList()
        val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)
        DEFAULTS.forEach {
            awaitRow(it)
            rule.onNodeWithText(it).assertIsDisplayed().assert(isButton)
        }
        rule.onNodeWithText(string(R.string.variation_add)).assertIsDisplayed().assert(isButton)
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).assertIsDisplayed()

        addVariation()
        nameField().performScrollTo().assertIsDisplayed()
        typeName("Incline")

        nameField().assert(
            SemanticsMatcher.expectValue(SemanticsProperties.Error, string(R.string.item_error_duplicate)),
        )
        rule.onNodeWithText(string(R.string.item_error_duplicate)).performScrollTo().assertIsDisplayed()
        rule.onNodeWithContentDescription(string(R.string.action_navigate_up)).assertIsDisplayed().performClick()
        rule.screenTitle(R.string.variation_list_title).assertIsDisplayed()
        back(app)
        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
    }
}
