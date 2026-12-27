package dk.rohden.denz.gyms.ui

import android.os.Looper
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isLessThan
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymPlateRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.showApp
import dk.rohden.denz.testing.string
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L
private const val GYM = "home"

// Tall enough for the whole inventory to be composed.
private const val TALL = "w411dp-h2400dp"

/** The equipment, weight sheets and plates of a gym in its editor. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en-rUS-$TALL")
class GymInventoryScreensTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    private fun openEditor(
        everythingAvailable: Boolean = false,
        unit: WeightUnit = WeightUnit.KG,
        stored: () -> Unit = {},
    ) {
        data.seed()
        data.useWeightUnit(unit)
        data.insert(gymRow(GYM, "Central gym", everythingAvailable = everythingAvailable))
        stored()
        rule.showApp(masterData = data)
        rule.navigationItem(R.string.plan_title).performClick()
        rule.showPlanTab(R.string.plan_tab_gyms).performClick()
        await("Central gym")
        rule.onNodeWithText("Central gym").performClick()
        await(string(R.string.gym_default_switch))
    }

    private fun available(vararg slugs: String) = slugs.forEach { data.insert(gymEquipmentRow(GYM, equipmentId(it))) }

    private fun await(text: String) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun awaitGone(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isEmpty() }

    private fun await(matcher: SemanticsMatcher) =
        rule.waitUntil(TIMEOUT_MILLIS) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    private fun settle() {
        rule.waitForIdle()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(DEBOUNCE_MILLIS))
        data.awaitWrites()
    }

    private fun toggle(label: String) = rule.onNode(isToggleable() and hasText(label))

    private fun everything() = toggle(string(R.string.gym_everything_available))

    private fun availability(name: String) = rule.onNode(isToggleable() and hasContentDescription(name))

    private val button = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    private fun openDetail(name: String) {
        rule.onNode(hasText(name) and button).performClick()
        await(string(R.string.gym_use_default))
    }

    private fun field(label: Int) = rule.onNode(hasSetTextAction() and hasText(string(label)))

    private fun type(
        label: Int,
        value: String,
    ) = field(label).performTextReplacement(value)

    private fun assertRow(
        name: String,
        summary: String,
    ) {
        await(hasText(name) and hasText(summary))
    }

    private fun stored(slug: String) =
        data.gymEquipmentRows(DefaultIds.derived("gym_equipment", GYM, equipmentId(slug))).single()

    private fun plateRows(grams: Int) = data.gymPlateRows(DefaultIds.derived("gym_plate", GYM, grams.toString()))

    private fun top(matcher: SemanticsMatcher) =
        rule
            .onNode(matcher)
            .fetchSemanticsNode()
            .boundsInRoot.top

    private fun plate(label: String) =
        rule.onNode(
            hasContentDescription(label) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
        )

    private fun SemanticsNodeInteraction.assertStateDescription(state: String) =
        assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, state))

    private fun openPlateSheet() {
        rule.onNodeWithText(string(R.string.gym_add_plate)).performClick()
        await(string(R.string.gym_plate_weight))
    }

    private fun addButton() = rule.onNodeWithText(string(R.string.gym_add))

    private fun addPlate(
        weight: String,
        pairs: Int = 1,
    ) {
        openPlateSheet()
        type(R.string.gym_plate_weight, weight)
        repeat(pairs - 1) {
            rule
                .onNodeWithContentDescription(string(R.string.stepper_increase, string(R.string.gym_plate_pairs)))
                .performClick()
        }
        addButton().performClick()
        awaitGone(hasText(string(R.string.gym_plate_weight)))
        data.awaitWrites()
    }

    @Test
    fun switchingEverythingAvailableOffListsEveryTypeAsAvailableWithUnlimitedPlates() {
        openEditor(everythingAvailable = true)
        rule.onNodeWithText("Barbell").assertDoesNotExist()

        everything().performClick()

        await(string(R.string.gym_equipment_section))
        data.awaitWrites()
        data
            .storedEquipment()
            .filterNot { it.archived || it.defaultKey == "equipment.bodyweight" }
            .forEach { availability(it.name).assertIsOn() }
        rule.onNodeWithText(string(R.string.gym_not_available)).assertDoesNotExist()
        toggle(string(R.string.gym_unlimited_plates)).assertIsOn()
    }

    @Test
    fun switchingEverythingAvailableOnAndOffKeepsTheInventory() {
        openEditor(everythingAvailable = true)
        everything().performClick()
        await("Cable")
        availability("Cable").performClick()
        await(string(R.string.gym_not_available))

        everything().performClick()
        awaitGone(hasText("Cable"))
        everything().performClick()

        await("Cable")
        availability("Cable").assertIsOff()
    }

    @Test
    fun cableMarkedAsNotAvailableMovesBelowTheHeadingAndTheSummaryCountDrops() {
        openEditor { available("cable", "dumbbell") }

        availability("Cable").performClick()

        await(isToggleable() and hasContentDescription("Cable") and isOff())
        rule.onNodeWithText(string(R.string.gym_not_available)).assertExists()
        rule.waitUntil(TIMEOUT_MILLIS) {
            top(hasText(string(R.string.gym_not_available))) < top(isToggleable() and hasContentDescription("Cable"))
        }
        assertThat(top(isToggleable() and hasContentDescription("Dumbbell")))
            .isLessThan(top(hasText(string(R.string.gym_not_available))))
        data.awaitWrites()
        assertThat(stored("cable").available).isFalse()
        assertThat(data.gymOverviews().single { it.id == GYM }.availableTypes).isEqualTo(1)
    }

    @Test
    fun aNewEquipmentTypeIsListedAsNotAvailable() {
        openEditor { available("cable") }

        data.equipmentRepository.saveName("squat-bar", "Safety squat bar", NewEquipment())

        await("Safety squat bar")
        availability("Safety squat bar").assertIsOff()
        assertThat(top(hasText(string(R.string.gym_not_available))))
            .isLessThan(top(isToggleable() and hasContentDescription("Safety squat bar")))
    }

    @Test
    fun bodyweightIsNotListed() {
        openEditor { available("cable") }
        await("Cable")

        rule.onNodeWithText("Bodyweight").assertDoesNotExist()
    }

    @Test
    fun aDumbbellRangeIsShownOnItsRow() {
        openEditor { available("dumbbell") }
        openDetail("Dumbbell")

        type(R.string.gym_range_from, "2")
        type(R.string.gym_range_to, "40")
        type(R.string.gym_range_step, "2")
        settle()

        assertRow("Dumbbell", "2–40 kg, step 2")
        assertThat(stored("dumbbell").rangeToKg).isEqualTo(40.0)
    }

    @Test
    fun aMachineRangeWithoutFromStartsAtTheStep() {
        openEditor { available("machine") }
        openDetail("Machine")

        type(R.string.gym_range_to, "100")
        type(R.string.gym_range_step, "5")
        settle()

        assertRow("Machine", "5–100 kg, step 5")
        assertThat(stored("machine").rangeFromKg).isEqualTo(5.0)
    }

    @Test
    fun aTypeWithoutARangeShowsItsDefaultStep() {
        openEditor { available("kettlebell") }

        assertRow("Kettlebell", "Default step +4 kg")
    }

    @Test
    fun useDefaultClearsTheRange() {
        openEditor {
            data.insert(
                gymEquipmentRow(GYM, equipmentId("kettlebell"))
                    .copy(rangeFromKg = 4.0, rangeToKg = 32.0, rangeStepKg = 4.0),
            )
        }
        assertRow("Kettlebell", "4–32 kg, step 4")
        openDetail("Kettlebell")

        rule.onNodeWithText(string(R.string.gym_use_default)).performClick()

        assertRow("Kettlebell", "Default step +4 kg")
        data.awaitWrites()
        assertThat(stored("kettlebell").rangeToKg).isNull()
    }

    @Test
    fun fromAboveToShowsAnErrorAndStoresNothing() {
        openEditor { available("dumbbell") }
        openDetail("Dumbbell")

        type(R.string.gym_range_from, "40")
        type(R.string.gym_range_to, "20")
        settle()

        rule.onNodeWithText(string(R.string.gym_range_from_above_to)).assertIsDisplayed()
        assertThat(stored("dumbbell").rangeFromKg).isNull()
        assertThat(stored("dumbbell").rangeToKg).isNull()
    }

    @Test
    fun aStepOutsideTheRulesShowsAnErrorAndStoresNothing() {
        openEditor { available("dumbbell") }
        openDetail("Dumbbell")
        type(R.string.gym_range_to, "40")
        val outOfRange = string(R.string.decimal_error_out_of_range, "0.01", "50")

        listOf(
            "0" to outOfRange,
            "-2" to outOfRange,
            "60" to outOfRange,
            "abc" to string(R.string.decimal_error_malformed),
        ).forEach { (step, error) ->
            type(R.string.gym_range_step, step)
            settle()

            rule.onNode(hasSetTextAction() and hasText(error)).assertIsDisplayed()
            assertThat(stored("dumbbell").rangeStepKg).isNull()
            assertThat(stored("dumbbell").rangeToKg).isNull()
        }
    }

    @Test
    fun aBarbellWithoutABarWeightShowsTheDefault() {
        openEditor { available("barbell") }

        assertRow("Barbell", "Bar 20 kg")
    }

    @Test
    fun aChangedBarWeightIsShownOnTheRow() {
        openEditor { available("barbell") }
        openDetail("Barbell")

        type(R.string.gym_bar_weight, "15")
        settle()

        assertRow("Barbell", "Bar 15 kg")
        assertThat(stored("barbell").barWeightKg).isEqualTo(15.0)
    }

    @Test
    fun theFourPlatesAddedToAHomeGymAreListedHeaviestFirst() {
        openEditor { available("barbell") }
        toggle(string(R.string.gym_unlimited_plates)).performClick()
        await(string(R.string.gym_add_plate))

        addPlate("5")
        addPlate("20", pairs = 2)
        addPlate("2.5")
        addPlate("10")

        val labels = listOf("20 kg", "10 kg", "5 kg", "2.5 kg")
        rule.waitUntil(TIMEOUT_MILLIS) {
            labels.all { rule.onAllNodes(hasContentDescription(it)).fetchSemanticsNodes().isNotEmpty() }
        }
        val tops =
            labels.map {
                top(hasContentDescription(it) and SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription))
            }
        assertThat(tops).isEqualTo(tops.sorted())
        plate("20 kg").assertStateDescription("2 pairs")
        listOf("10 kg", "5 kg", "2.5 kg").forEach { plate(it).assertStateDescription("1 pair") }
        assertThat(data.gymRow(GYM)?.platesUnlimited).isEqualTo(false)
    }

    // A dialog with a text field never settles under Robolectric at the wider phone width.
    @Test
    @Config(qualifiers = "en-rUS-w320dp-h2400dp")
    fun aDuplicateOrInvalidPlateShowsAnErrorAndStoresNothing() {
        openLimited(20_000)
        openPlateSheet()

        rule
            .onNode(
                hasContentDescription(string(R.string.gym_plate_pairs)) and
                    SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
            ).performClick()
        rule.onNode(hasSetTextAction() and hasText(string(R.string.stepper_enter_number))).performTextReplacement("0")
        rule.onNodeWithText(string(R.string.decimal_error_out_of_range, "1", "20")).assertExists()
        rule.onNodeWithText(string(R.string.stepper_confirm)).assertIsNotEnabled()

        rule.onNodeWithText(string(R.string.account_cancel)).performClick()

        type(R.string.gym_plate_weight, "20")
        rule.onNodeWithText(string(R.string.gym_plate_duplicate)).assertExists()
        addButton().assertIsNotEnabled()

        type(R.string.gym_plate_weight, "0")
        rule
            .onNode(
                hasSetTextAction() and hasText(string(R.string.decimal_error_out_of_range, "0.01", "50")),
            ).assertExists()
        addButton().assertIsNotEnabled()

        data.awaitWrites()
        assertThat(plateRows(20_000).single().localRevision).isEqualTo(1)
        assertThat(plateRows(15_000)).isEmpty()
        assertThat(plateRows(0)).isEmpty()
    }

    @Test
    fun aRemovedPlateIsBackWithItsPairsAfterUndo() {
        openLimited(2_500, pairs = 3)

        rule.onNodeWithContentDescription(string(R.string.gym_remove_plate, "2.5 kg")).performClick()

        awaitGone(hasContentDescription("2.5 kg"))
        data.awaitWrites()
        assertThat(plateRows(2_500).single().pairs).isEqualTo(0)
        rule.onNodeWithText(string(R.string.action_undo)).performClick()

        await(hasContentDescription("2.5 kg"))
        plate("2.5 kg").assertStateDescription("3 pairs")
        data.awaitWrites()
        assertThat(plateRows(2_500).single().pairs).isEqualTo(3)
        assertThat(plateRows(2_500).single().deletedAt).isNull()
    }

    @Test
    fun aPlateWeightThatSyncStoredTwiceIsOnePlateInTheEditor() {
        openEditor {
            data.insert(gymPlateRow(GYM, 2_500, pairs = 1))
            data.insert(gymPlateRow(GYM, 2_500, pairs = 3).copy(id = "synced-plate"))
            useLimitedPlates()
        }
        await(string(R.string.gym_add_plate))
        val derived = DefaultIds.derived("gym_plate", GYM, "2500")

        fun pairs() = data.gymPlateRows(derived, "synced-plate").map { it.pairs }
        rule.onAllNodesWithContentDescription(string(R.string.gym_remove_plate, "2.5 kg")).assertCountEquals(1)
        plate("2.5 kg").assertStateDescription("3 pairs")

        rule.onNodeWithContentDescription(string(R.string.gym_remove_plate, "2.5 kg")).performClick()

        awaitGone(hasContentDescription("2.5 kg"))
        data.awaitWrites()
        assertThat(pairs()).containsExactly(0, 0)
        rule.onNodeWithText(string(R.string.action_undo)).performClick()
        await(hasContentDescription("2.5 kg"))
        plate("2.5 kg").assertStateDescription("3 pairs")
        data.awaitWrites()
        assertThat(pairs()).containsExactly(3, 3)
    }

    @Test
    fun aRemovedPlateWeightAddedAgainIsListedOnce() {
        openEditor {
            data.insert(gymPlateRow(GYM, 2_500, pairs = 0))
            useLimitedPlates()
        }
        await(string(R.string.gym_add_plate))

        addPlate("2.5", pairs = 2)

        await(hasContentDescription("2.5 kg"))
        plate("2.5 kg").assertStateDescription("2 pairs")
        assertThat(plateRows(2_500).single().pairs).isEqualTo(2)
    }

    @Test
    @Config(qualifiers = "da-rDK-$TALL")
    fun aDanishPlateIsStoredInKilogramsAndShownWithAComma() {
        openLimited(20_000)

        addPlate("1,25")

        await(hasContentDescription("1,25 kg"))
        plate("1,25 kg").assertIsDisplayed()
        assertThat(plateRows(1_250).single().weightKg).isEqualTo(1.25)
    }

    @Test
    fun aPoundRangeIsShownInKilogramsAfterTheUnitSwitchesAndStaysStored() {
        openEditor(unit = WeightUnit.LB) { available("dumbbell") }
        openDetail("Dumbbell")
        type(R.string.gym_range_from, "5")
        type(R.string.gym_range_to, "100")
        type(R.string.gym_range_step, "5")
        settle()
        assertRow("Dumbbell", "5–100 lb, step 5")
        val storedBefore = stored("dumbbell")

        data.useWeightUnit(WeightUnit.KG)

        assertRow("Dumbbell", "2.27–45.36 kg, step 2.27")
        data.awaitWrites()
        assertThat(stored("dumbbell")).isEqualTo(storedBefore)
    }

    @Test
    fun aBrokenStoredRangeShowsTheDefaultStep() {
        openEditor {
            data.insert(
                gymEquipmentRow(GYM, equipmentId("dumbbell"))
                    .copy(rangeFromKg = 2.0, rangeToKg = 40.0, rangeStepKg = 0.0),
            )
        }

        assertRow("Dumbbell", "Default step +2 kg")
    }

    private fun useLimitedPlates() {
        data.gymInventoryRepository.setPlatesUnlimited(GYM, false)
        data.awaitWrites()
    }

    private fun openLimited(
        grams: Int,
        pairs: Int = 1,
    ) {
        openEditor {
            data.insert(gymPlateRow(GYM, grams, pairs))
            useLimitedPlates()
        }
        await(string(R.string.gym_add_plate))
    }
}
