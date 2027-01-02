package dk.rohden.denz.designsystem.chart

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.units.DistanceUnit
import dk.rohden.denz.domain.units.UnitDefaults
import dk.rohden.denz.domain.units.ValueKind
import dk.rohden.denz.domain.units.WeightUnit
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

private const val DESCRIPTION = "Top set, last 6 months"
private const val MINI = "Bodyweight"

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "en-rUS-w411dp-h891dp-xhdpi")
class DenzLineChartTest {
    @get:Rule
    val rule = createComposeRule()

    private val model = mutableStateOf(sampleModel())
    private val pager = PagerState(currentPage = 1) { 2 }
    private val scroll = ScrollState(0)

    // A view to the right of another in a pager, as Progress is in Home, and longer than the screen.
    private fun show() {
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    Surface {
                        HorizontalPager(pager) {
                            Column(Modifier.verticalScroll(scroll).padding(horizontal = 16.dp)) {
                                DenzLineChart(model.value, DESCRIPTION)
                                DenzMiniChart(model.value, MINI)
                                Spacer(Modifier.height(1000.dp))
                            }
                        }
                    }
                }
            }
        }
        settle()
    }

    // The model is built off the main thread and drawn before the chart answers to touch.
    private fun settle() {
        repeat(5) {
            rule.waitForIdle()
            rule.onRoot().captureToImage()
            Thread.sleep(50)
        }
    }

    private fun chart() = rule.onNodeWithContentDescription(DESCRIPTION)

    private fun awaitText(text: String) {
        // The marker is reported as the chart draws, which nothing but a capture does here.
        rule.waitUntil(5_000) {
            rule.onRoot().captureToImage()
            rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(text).assertIsDisplayed()
    }

    @Test
    fun aTapShowsTheNearestDateAndValueAndKeepsThem() {
        show()

        chart().performTouchInput { click(percentOffset(0.99f, 0.5f)) }

        awaitText("110 kg (Aug 30, 2026)")
        awaitText("Personal record")
    }

    @Test
    fun aSidewaysDragMovesTheMarkerWithoutSwitchingViews() {
        show()

        chart().performTouchInput {
            down(percentOffset(0.15f, 0.5f))
            repeat(20) { moveBy(percentOffset(0.042f, 0f)) }
        }

        awaitText("110 kg (Aug 30, 2026)")
        chart().performTouchInput { up() }
        rule.waitUntil(5_000) {
            rule.onRoot().captureToImage()
            rule.onAllNodesWithText("110 kg (Aug 30, 2026)").fetchSemanticsNodes().isEmpty()
        }
        assertThat(pager.currentPage).isEqualTo(1)
        assertThat(scroll.value).isEqualTo(0)
    }

    @Test
    fun aVerticalDragOnTheChartScrollsTheScreen() {
        show()

        chart().performTouchInput { swipeUp() }
        rule.waitForIdle()

        assertThat(scroll.value).isGreaterThan(0)
        assertThat(pager.currentPage).isEqualTo(1)
    }

    @Test
    fun aSwipeOverTheMiniChartSwitchesViews() {
        show()

        rule.onNodeWithContentDescription(MINI).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertThat(pager.currentPage).isEqualTo(0)
    }

    @Test
    fun theFocusedRecordIsShownWhenTheChartOpensAndUnitsAndRegionUpdateInPlace() {
        model.value = sampleModel(focusedDate = FIRST_DAY.plusDays(108))
        show()

        awaitText("105 kg (Jun 19, 2026)")
        awaitText("Personal record")
        model.value = model.value.copy(units = UnitDefaults(WeightUnit.LB, DistanceUnit.KM))
        awaitText("231.5 lb (Jun 19, 2026)")
    }

    @Test
    fun aPaceSaysThatLowerIsFaster() {
        model.value = sampleModel(kind = ValueKind.PACE)
        show()

        rule.onNodeWithText("Lower is faster").assertIsDisplayed()
    }

    @Test
    fun aChartWithoutPointsDrawsNothing() {
        model.value = sampleModel().copy(series = listOf(emptyList()))
        rule.setContent { DenzTheme { ProvideRegionalSettings { DenzLineChart(model.value, DESCRIPTION) } } }

        chart().assertDoesNotExist()
    }
}
