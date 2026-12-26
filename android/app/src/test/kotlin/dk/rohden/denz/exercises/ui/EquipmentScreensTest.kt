package dk.rohden.denz.exercises.ui

import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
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
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.planTab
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
import org.robolectric.annotation.Config
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** The default types by name, with what their row says below it. */
private val ROWS =
    listOf(
        "Barbell" to "Total incl. bar · +2.5 kg",
        "Bodyweight" to "Bodyweight · +2.5 kg",
        "Cable" to "Stack · +5 kg",
        "Dumbbell" to "Per hand (pair) · +2 kg",
        "Exercise Bike" to "Bodyweight",
        "EZ Bar" to "Total incl. bar · +2.5 kg",
        "Kettlebell" to "Single implement · +4 kg",
        "Machine" to "Stack · +5 kg",
        "Resistance Band" to "Assisted",
        "Rowing Machine" to "Bodyweight",
        "Smith Machine" to "Total incl. bar · +2.5 kg",
        "Trap Bar" to "Total incl. bar · +2.5 kg",
        "Treadmill" to "Bodyweight",
    )

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS")
class EquipmentScreensTest {
    @get:Rule
    val rule = createComposeRule()

    private val data = MasterDataFixture()

    @Before
    fun seed() {
        data.seed()
        data.useWeightUnit(WeightUnit.KG)
    }

    @After
    fun close() = data.close()

    private fun openList(): AppHandles {
        val app = rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.onNodeWithContentDescription(string(R.string.action_more_options)).performClick()
        rule.onNodeWithText(string(R.string.plan_manage_equipment)).performClick()
        awaitRow("Barbell")
        return app
    }

    private fun back(app: AppHandles) = rule.runOnIdle { app.backDispatcher.onBackPressed() }

    // A row merges its two texts, so the name has to be one of them as a whole.
    private fun row(
        name: String,
        summary: String? = null,
    ) = if (summary == null) hasText(name) else hasText(name) and hasText(summary)

    private fun awaitRow(
        name: String,
        summary: String? = null,
    ) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNode(hasScrollToIndexAction()).performScrollToNode(row(name, summary)) }.isSuccess
        }
    }

    private val nameMatcher get() = hasSetTextAction() and hasText(string(R.string.item_name))

    private val incrementMatcher get() = hasSetTextAction() and hasText(string(R.string.equipment_increment))

    private fun nameField() = rule.onNode(nameMatcher)

    private fun incrementField() = rule.onNode(incrementMatcher)

    private fun showInNames() = rule.onNode(isToggleable() and hasText(string(R.string.equipment_show_in_name)))

    private fun awaitEditor() =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(incrementMatcher).fetchSemanticsNodes().isNotEmpty() }

    // Another row's summary can be the same word as a name.
    private fun named(name: String) =
        SemanticsMatcher("row of $name") {
            it.config
                .getOrNull(SemanticsProperties.Text)
                ?.firstOrNull()
                ?.text == name
        }

    private fun openRow(name: String) {
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.onAllNodes(hasScrollToIndexAction()).fetchSemanticsNodes().isNotEmpty() &&
                runCatching { rule.onNode(hasScrollToIndexAction()).performScrollToNode(named(name)) }.isSuccess
        }
        rule.onNode(named(name)).performClick()
        awaitEditor()
    }

    private fun addType() {
        rule.onNodeWithText(string(R.string.equipment_add)).performClick()
        awaitEditor()
    }

    // Typed values are stored a short while after typing stops.
    private fun settle() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun typeName(name: String) {
        nameField().performTextReplacement(name)
        settle()
    }

    private fun typeIncrement(value: String) {
        incrementField().performTextReplacement(value)
        settle()
    }

    private fun stored(name: String) = checkNotNull(data.equipmentNamed(name))

    private fun own() = data.storedEquipment().filter { it.defaultKey == null }

    @Test
    fun theOverflowOpensTheTypesByNameWithConventionIncrementAndAPinnedAddAction() {
        openList()

        rule.screenTitle(R.string.equipment_list_title).assertIsDisplayed()
        val tops =
            ROWS.take(3).map { (name, summary) ->
                rule
                    .onNode(row(name, summary))
                    .assertIsDisplayed()
                    .getBoundsInRoot()
                    .top.value
            }
        assertThat(tops).isEqualTo(tops.sorted())
        val add = rule.onNodeWithText(string(R.string.equipment_add)).assertIsDisplayed()
        assertThat(add.getBoundsInRoot().top.value).isGreaterThan(
            rule
                .onRoot()
                .getBoundsInRoot()
                .bottom.value * 0.6f,
        )
        awaitRow("Treadmill")
        add.assertIsDisplayed()
    }

    @Test
    fun firstLaunchOfflineAndSignedOutListsTheDefaultsWithTheirConventionsAndIncrements() {
        openList()

        ROWS.forEach { (name, summary) ->
            awaitRow(name, summary)
            rule.onNode(row(name, summary)).assertIsDisplayed()
        }
        assertThat(data.storedEquipment().size).isEqualTo(ROWS.size)
    }

    @Test
    fun backFromTheListReturnsToTheExercisesTab() {
        val app = openList()

        back(app)

        rule.screenTitle(R.string.plan_title).assertIsDisplayed()
        rule.planTab(R.string.plan_tab_exercises).assertIsSelected()
    }

    @Test
    fun anAddedTypeIsStoredWithoutSavingWithItsDefaultsAndIncrement() {
        val app = openList()
        addType()
        rule.screenTitle(R.string.equipment_new_title).assertIsDisplayed()
        showInNames().assertIsOn()

        typeName("Safety squat bar")
        typeIncrement("2.5")

        val type = stored("Safety squat bar")
        assertThat(type.defaultConvention).isEqualTo("total_incl_bar")
        assertThat(type.defaultIncrementKg).isEqualTo(2.5)
        assertThat(type.showInName).isEqualTo(true)
        assertThat(type.syncedRevision).isEqualTo(0L)
        back(app)
        awaitRow("Safety squat bar", "Total incl. bar · +2.5 kg")
    }

    @Test
    fun leavingANewTypeWithoutANameStoresNothing() {
        val app = openList()
        addType()

        back(app)

        rule.screenTitle(R.string.equipment_list_title).assertIsDisplayed()
        data.awaitWrites()
        assertThat(own()).isEmpty()
    }

    @Test
    fun aUsedNameShowsAnInlineErrorAndIsNotStored() {
        openList()
        addType()

        typeName("CABLE")

        rule.onNodeWithText(string(R.string.item_error_duplicate)).assertIsDisplayed()
        assertThat(own()).isEmpty()
        assertThat(stored("Cable").localRevision).isEqualTo(1L)
    }

    @Test
    fun spacesFortyOneCharactersOrALineBreakShowAnInlineErrorAndAreNotStored() {
        openList()
        addType()
        val tooLong =
            RuntimeEnvironment.getApplication().resources.getQuantityString(R.plurals.item_error_too_long, 40, 40)

        listOf(
            "   " to string(R.string.item_error_empty),
            "a".repeat(41) to tooLong,
            "Safety\nbar" to string(R.string.item_error_invalid_characters),
        ).forEach { (input, error) ->
            typeName(input)

            rule.onNodeWithText(error).assertIsDisplayed()
            assertThat(own(), name = input).isEmpty()
        }
    }

    @Test
    fun clearingTheIncrementLeavesTheTypeWithoutOne() {
        val app = openList()
        openRow("Cable")
        incrementField().assert(hasText("5"))

        typeIncrement("")

        rule.onNodeWithText(string(R.string.equipment_increment_none)).assertIsDisplayed()
        assertThat(stored("Cable").defaultIncrementKg).isNull()
        back(app)
        awaitRow("Cable", "Stack")
    }

    @Test
    @Config(qualifiers = "da-rDK")
    fun aDanishCommaIsStoredAndShownInKilograms() {
        val app = openList()
        openRow("Barbell")
        incrementField().assert(hasText("2,5"))

        typeIncrement("1,25")

        assertThat(stored("Barbell").defaultIncrementKg).isEqualTo(1.25)
        incrementField().assert(hasText("1,25")).assert(hasText("kg"))
        back(app)
        awaitRow("Barbell", "Total incl. bar · +1,25 kg")
    }

    @Test
    fun theUnitShowsTheStepConvertedWithoutRewritingIt() {
        data.useWeightUnit(WeightUnit.LB)

        openList()

        awaitRow("Barbell", "Total incl. bar · +5.51 lb")
        openRow("Barbell")
        incrementField().assert(hasText("5.51")).assert(hasText("lb"))
        settle()
        assertThat(stored("Barbell").defaultIncrementKg).isEqualTo(2.5)
        assertThat(stored("Barbell").localRevision).isEqualTo(1L)
    }

    @Test
    fun anInvalidIncrementShowsTheRangeOrFormatAndIsNotStored() {
        openList()
        openRow("Barbell")
        val range = string(R.string.decimal_error_out_of_range, "0.01", "50")

        listOf("0" to range, "-2" to range, "60" to range, "abc" to string(R.string.decimal_error_malformed))
            .forEach { (input, error) ->
                typeIncrement(input)

                rule.onNodeWithText(error).assertIsDisplayed()
                assertThat(stored("Barbell").defaultIncrementKg, name = input).isEqualTo(2.5)
            }
        assertThat(stored("Barbell").localRevision).isEqualTo(1L)
    }

    @Test
    fun theConventionSheetExplainsEachConventionAndStoresTheChoiceAtOnce() {
        openList()
        openRow("Kettlebell")

        rule.onNodeWithText(string(R.string.equipment_convention)).performClick()

        listOf(
            R.string.convention_total_incl_bar_explanation,
            R.string.convention_per_hand_explanation,
            R.string.convention_single_explanation,
            R.string.convention_stack_explanation,
            R.string.convention_bodyweight_explanation,
            R.string.convention_weighted_explanation,
            R.string.convention_assisted_explanation,
        ).forEach { rule.onNodeWithText(string(it)).performScrollTo().assertIsDisplayed() }
        rule.onNode(isSelectable() and hasText(string(R.string.convention_single))).assertIsSelected()

        rule.onNode(isSelectable() and hasText(string(R.string.convention_per_hand))).performScrollTo().performClick()
        data.awaitWrites()

        assertThat(stored("Kettlebell").defaultConvention).isEqualTo("per_hand")
        rule.onNodeWithText(string(R.string.convention_per_hand)).assertIsDisplayed()
        rule.onNodeWithText(string(R.string.convention_single_explanation)).assertDoesNotExist()
    }

    @Test
    fun theSwitchIsOffForBodyweightAndItsChangeIsStored() {
        openList()
        openRow("Bodyweight")

        showInNames().assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Switch)).assertIsOff()
        showInNames().performClick()
        data.awaitWrites()

        showInNames().assertIsOn()
        assertThat(stored("Bodyweight").showInName).isEqualTo(true)
    }
}
