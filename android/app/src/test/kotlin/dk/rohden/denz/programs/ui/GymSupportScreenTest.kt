package dk.rohden.denz.programs.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dk.rohden.denz.R
import dk.rohden.denz.navigation.turnOnTalkBack
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.dayRow
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import dk.rohden.denz.testing.phaseRow
import dk.rohden.denz.testing.programRow
import dk.rohden.denz.testing.sessionRow
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.string
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The gyms that support a program, on its screen. */
@RunWith(RobolectricTestRunner::class)
// Wide enough for every pill; on a phone the last ones are gathered in "+N".
@Config(qualifiers = "en-rUS-w599dp-h891dp")
class GymSupportScreenTest {
    @get:Rule(order = 0)
    val data = MasterDataFixture()

    @get:Rule(order = 1)
    val rule = createComposeRule()

    @Before
    fun program() {
        data.seed()
        data.insert(programRow("p", "Split"))
        data.insertPhases(phaseRow("ph", "p"))
        data.insertDays(dayRow("d", "p", "ph"))
        data.insertSessions(sessionRow("push", "p", "d", name = "Push"))
        data.insertBlocks(
            blockRow("b", "p", "push", exerciseId("chest_press"))
                .copy(optionId = optionId("chest_press", "barbell", "total_incl_bar")),
            blockRow("fly", "p", "push", exerciseId("face_pull"), position = 1),
        )
        data.insertSets(setRow("s", "p", "b", 0))
        data.insert(gymRow("c", "Central"), gymRow("h", "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow("h", equipmentId("dumbbell")))
    }

    private fun supported(gym: String) = string(R.string.program_gym_supported, gym)

    private val missing get() = string(R.string.program_gym_missing, "Home", "Barbell, Cable")

    @Test
    fun everyGymHasANamedPillWithItsIconAndTextAndATapExplainsIt() {
        turnOnTalkBack()
        rule.openProgram(data, "Split")

        rule.await(hasContentDescription(supported("Central")))
        rule.onNodeWithContentDescription(supported("Central")).assertIsDisplayed()
        rule.onNodeWithContentDescription(missing).assertIsDisplayed()
        rule.onNodeWithContentDescription(missing).performClick()

        rule.await(hasText(string(R.string.program_gym_missing_reason, "Barbell, Cable")))
        rule.onNodeWithText(string(R.string.program_gym_missing_reason, "Barbell, Cable")).assertIsDisplayed()
    }

    @Test
    fun aGymThatGetsTheEquipmentIsShownAsSupported() {
        rule.openProgram(data, "Split")
        rule.await(hasContentDescription(missing))

        data.insert(gymEquipmentRow("h", equipmentId("barbell")), gymEquipmentRow("h", equipmentId("cable")))

        rule.await(hasContentDescription(supported("Home")))
        rule.awaitGone(hasContentDescription(missing))
    }
}
