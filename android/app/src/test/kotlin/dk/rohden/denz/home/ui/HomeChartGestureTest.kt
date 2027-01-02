package dk.rohden.denz.home.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.chart.DenzLineChart
import dk.rohden.denz.designsystem.chart.DenzMiniChart
import dk.rohden.denz.designsystem.chart.sampleModel
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.NoWelcomeActions
import dk.rohden.denz.testing.NoWorkoutActions
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val LINE = "Interactive chart"
private const val MINI = "Static chart"

/** Charts on the Progress view, which sits beside Current in Home's pager. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class HomeChartGestureTest {
    @get:Rule
    val rule = createComposeRule()

    private var selected by mutableStateOf(HomeView.PROGRESS)
    private val scroll = ScrollState(0)

    private fun show() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    HomeScreen(
                        uiState = HomeUiState(selectedView = selected, workoutLive = false),
                        onSelectView = { selected = it },
                        onStartEmpty = {},
                        welcomeActions = NoWelcomeActions,
                        workoutActions = NoWorkoutActions,
                        progressContent = { padding ->
                            Column(Modifier.verticalScroll(scroll).padding(padding).padding(horizontal = 16.dp)) {
                                DenzLineChart(sampleModel(), LINE)
                                DenzMiniChart(sampleModel(), MINI)
                                Spacer(Modifier.height(1000.dp))
                            }
                        },
                    )
                }
            }
        }
        repeat(5) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(50)
        }
    }

    @Test
    fun aSwipeOverAStaticChartSwitchesToCurrent() {
        show()

        rule.onNodeWithContentDescription(MINI).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertThat(selected).isEqualTo(HomeView.CURRENT)
    }

    @Test
    fun aSidewaysDragOnAnInteractiveChartStaysOnProgress() {
        show()

        rule.onNodeWithContentDescription(LINE).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertThat(selected).isEqualTo(HomeView.PROGRESS)
    }

    @Test
    fun aVerticalDragOnTheChartScrolls() {
        show()

        rule.onNodeWithContentDescription(LINE).performTouchInput { swipeUp() }
        rule.waitForIdle()

        assertThat(scroll.value).isGreaterThan(0)
        assertThat(selected).isEqualTo(HomeView.PROGRESS)
    }
}
