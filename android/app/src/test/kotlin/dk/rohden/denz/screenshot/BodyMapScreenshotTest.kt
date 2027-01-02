package dk.rohden.denz.screenshot

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.bodymap.BodyMap
import dk.rohden.denz.domain.bodymap.BodyMapLevels
import dk.rohden.denz.domain.bodymap.Emphasis
import dk.rohden.denz.domain.bodymap.MuscleRegions
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters

/** The body map at every level, large and at the size on a card. */
@RunWith(ParameterizedRobolectricTestRunner::class)
class BodyMapScreenshotTest(
    private val case: MatrixCase,
) {
    @get:Rule
    val rule = createComposeRule()

    @Before
    fun setUp() = case.applyToEnvironment()

    @Test
    fun theBodyMapMatchesItsGoldenAndIsAccessible() = capture("BodyMap")

    @Test
    fun theBodyMapInGreyscaleMatchesItsGolden() =
        capture(
            "BodyMapGreyscale",
            Modifier.graphicsLayer {
                colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
            },
        )

    private fun capture(
        subject: String,
        modifier: Modifier = Modifier,
    ) {
        // Neutral, light and strong in turn.
        val mixed =
            MuscleRegions.defaultKeys
                .sorted()
                .mapIndexed { index, key -> key to Emphasis.entries[index % Emphasis.entries.size] }
                .toMap()
        val maps =
            listOf(emptyMap(), mixed, MuscleRegions.defaultKeys.associateWith { Emphasis.STRONG })
                .map(BodyMapLevels::from)
        rule.setContent {
            MatrixHost {
                // The colour of a card, which the maps are drawn on.
                Column(modifier.background(MaterialTheme.colorScheme.surfaceContainerHighest).padding(16.dp)) {
                    maps.forEach { BodyMap(it, "Targets", Modifier.height(200.dp)) }
                    BodyMap(maps[1], "Targets on a card", Modifier.height(88.dp))
                }
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot(subject, case)
    }

    companion object {
        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.of(Device.Phone).filter { it.fontScale < 1f }
    }
}
