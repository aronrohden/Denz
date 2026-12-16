package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.screenshot.MatrixCase
import dk.rohden.denz.screenshot.MatrixHost
import dk.rohden.denz.screenshot.captureMatrixScreenshot
import dk.rohden.denz.screenshot.checkAccessibility
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

@RunWith(ParameterizedRobolectricTestRunner::class)
class StatusIndicatorsScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun indicatorsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                Surface {
                    Row(Modifier.padding(16.dp)) {
                        StatusIcon(
                            FitnessMeaning.PersonalRecord,
                            R.drawable.ic_status_record,
                            "Personal record",
                            Modifier.size(48.dp),
                        )
                        StatusIcon(
                            FitnessMeaning.GoalAchieved,
                            R.drawable.ic_status_goal_achieved,
                            "Goal achieved",
                            Modifier.size(48.dp),
                        )
                        StatusIcon(FitnessMeaning.Missed, R.drawable.ic_status_missed, "Missed", Modifier.size(48.dp))
                        StatusIcon(
                            FitnessMeaning.ProgressOnTrack,
                            R.drawable.ic_status_progress,
                            "Progress on track",
                            Modifier.size(48.dp),
                        )
                    }
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("StatusIndicators", case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
