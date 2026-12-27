package dk.rohden.denz.screenshot

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import dk.rohden.denz.R
import dk.rohden.denz.gyms.ui.GymRow
import dk.rohden.denz.gyms.ui.GymsTab
import dk.rohden.denz.gyms.ui.GymsUiState
import dk.rohden.denz.navigation.showPlanTab
import dk.rohden.denz.plan.ui.PlanScreen
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@OptIn(ExperimentalRoborazziApi::class)
@RunWith(ParameterizedRobolectricTestRunner::class)
class GymsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun listMatchesItsGoldenAndIsAccessible() {
        show(
            listOf(
                GymRow("home", "Home", isDefault = true, equipmentTypes = 8),
                GymRow("central", "Central", isDefault = false, equipmentTypes = null),
                GymRow("hotel", "Hotel by the harbour in Aarhus", isDefault = false, equipmentTypes = 1),
            ),
        )

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Gyms", case)
    }

    @Test
    fun emptyListMatchesItsGoldenAndIsAccessible() {
        show(emptyList())

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("GymsEmpty", case)
    }

    private fun show(rows: List<GymRow>) {
        rule.setContent {
            MatrixHost {
                PlanScreen(
                    onManageMuscleGroups = {},
                    onManageEquipment = {},
                    onManageVariations = {},
                    onNewExercise = {},
                    exercisesContent = {},
                    onNewGym = {},
                    onNewProgram = {},
                    programsContent = {},
                    gymsContent = { GymsTab(GymsUiState(loaded = true, rows = rows), it, onOpen = {}) },
                )
            }
        }
        // Without a touch there is no ripple, which would still be fading when the screen is captured.
        rule.showPlanTab(R.string.plan_tab_gyms).performSemanticsAction(SemanticsActions.OnClick)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
