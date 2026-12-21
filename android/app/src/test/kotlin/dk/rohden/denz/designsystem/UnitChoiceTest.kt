package dk.rohden.denz.designsystem

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class UnitChoiceTest {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @Test
    fun unitEnumsExposeSharedLabelResources() {
        assertThat(WeightUnit.KG.labelResourceId).isEqualTo(R.string.unit_kg)
        assertThat(WeightUnit.LB.labelResourceId).isEqualTo(R.string.unit_lb)
        assertThat(DistanceUnit.KM.labelResourceId).isEqualTo(R.string.unit_km)
        assertThat(DistanceUnit.MI.labelResourceId).isEqualTo(R.string.unit_mi)
    }

    @Test
    fun weightChoiceShowsOneSelectedSegmentAndReportsTheSettingName() {
        val selections = mutableListOf<WeightUnit>()
        rule.setContent {
            dk.rohden.denz.designsystem.theme.DenzTheme {
                var selectedUnit by remember { mutableStateOf(WeightUnit.KG) }
                WeightUnitChoice(
                    title = "Weight unit",
                    selectedUnit = selectedUnit,
                    onSelect = {
                        selectedUnit = it
                        selections += it
                    },
                )
            }
        }

        rule.onNodeWithContentDescription("Weight unit, kg").assertIsDisplayed().assertIsSelected()
        rule.onNodeWithContentDescription("Weight unit, kg").assertHasClickAction()
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()

        assertThat(selections.last()).isEqualTo(WeightUnit.LB)
    }

    @Test
    fun twoHundredPercentFontScaleUsesAReadableRadioSheet() {
        RuntimeEnvironment.setFontScale(2f)
        val selections = mutableListOf<WeightUnit>()
        rule.setContent {
            dk.rohden.denz.designsystem.theme.DenzTheme {
                var selectedUnit by remember { mutableStateOf(WeightUnit.KG) }
                WeightUnitChoice(
                    title = "Weight unit",
                    selectedUnit = selectedUnit,
                    onSelect = {
                        selectedUnit = it
                        selections += it
                    },
                )
            }
        }

        rule
            .onNodeWithContentDescription("Weight unit, kg, Change")
            .assertIsDisplayed()
            .assertTextEquals("kg · Change")
            .performClick()
        rule.onNodeWithText("Choose Weight unit").assertIsDisplayed()
        rule.onNodeWithContentDescription("Weight unit, kg").assertIsSelected()
        rule.onNodeWithContentDescription("Weight unit, lb").assertIsDisplayed().assertHasClickAction()
        rule.onNodeWithContentDescription("Weight unit, lb").performClick()

        assertThat(selections.last()).isEqualTo(WeightUnit.LB)
    }
}
