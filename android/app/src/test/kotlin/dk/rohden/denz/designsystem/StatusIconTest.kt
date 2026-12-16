package dk.rohden.denz.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.theme.DenzTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class StatusIconTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @Config(qualifiers = "notnight")
    fun personalRecordIndicatorShowsGoldWithARecordIconAndATalkBackDescription() {
        rule.setContent {
            DenzTheme {
                StatusIcon(
                    meaning = FitnessMeaning.PersonalRecord,
                    icon = R.drawable.ic_status_record,
                    contentDescription = "Personal record",
                    modifier = Modifier.size(96.dp),
                )
            }
        }

        val indicator = rule.onNodeWithContentDescription("Personal record")
        indicator.assertIsDisplayed()
        val pixels = indicator.captureToImage().toPixelMap()
        val gold = Color(0xFF8A6A1F)
        val hasGold = (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == gold } }
        assertThat(hasGold).isTrue()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun progressOnTrackIndicatorShowsTheProgressColourWithAnIconAndATalkBackDescription() {
        rule.setContent {
            DenzTheme {
                StatusIcon(
                    meaning = FitnessMeaning.ProgressOnTrack,
                    icon = R.drawable.ic_status_progress,
                    contentDescription = "On track",
                    modifier = Modifier.size(96.dp),
                )
            }
        }

        val indicator = rule.onNodeWithContentDescription("On track")
        indicator.assertIsDisplayed()
        val pixels = indicator.captureToImage().toPixelMap()
        val progress = Color(0xFF606342)
        val hasProgressColour =
            (0 until pixels.width).any { x -> (0 until pixels.height).any { y -> pixels[x, y] == progress } }
        assertThat(hasProgressColour).isTrue()
    }

    @Test
    @Config(qualifiers = "notnight")
    fun goalAchievedAndMissedIndicatorsAreToldApartByTheirIconsInGreyscale() {
        rule.setContent {
            DenzTheme {
                Row(Modifier.background(Color.White)) {
                    StatusIcon(
                        FitnessMeaning.GoalAchieved,
                        R.drawable.ic_status_goal_achieved,
                        "Goal achieved",
                        Modifier.size(96.dp),
                    )
                    StatusIcon(FitnessMeaning.Missed, R.drawable.ic_status_missed, "Missed", Modifier.size(96.dp))
                }
            }
        }

        val achieved = rule.onNodeWithContentDescription("Goal achieved").greyscaleInk()
        val missed = rule.onNodeWithContentDescription("Missed").greyscaleInk()

        val differing = achieved.indices.count { achieved[it] != missed[it] }
        assertThat(differing.toFloat() / achieved.size).isGreaterThan(0.02f)
    }

    @Test
    @Config(qualifiers = "notnight")
    fun progressOnTrackIsToldApartFromTheOtherMeaningsByItsIconInGreyscale() {
        rule.setContent {
            DenzTheme {
                Row(Modifier.background(Color.White)) {
                    StatusIcon(
                        FitnessMeaning.ProgressOnTrack,
                        R.drawable.ic_status_progress,
                        "On track",
                        Modifier.size(64.dp),
                    )
                    StatusIcon(
                        FitnessMeaning.PersonalRecord,
                        R.drawable.ic_status_record,
                        "Record",
                        Modifier.size(64.dp),
                    )
                    StatusIcon(
                        FitnessMeaning.GoalAchieved,
                        R.drawable.ic_status_goal_achieved,
                        "Goal achieved",
                        Modifier.size(64.dp),
                    )
                    StatusIcon(FitnessMeaning.Missed, R.drawable.ic_status_missed, "Missed", Modifier.size(64.dp))
                }
            }
        }

        val progress = rule.onNodeWithContentDescription("On track").greyscaleInk()
        val others =
            listOf(
                "Record",
                "Goal achieved",
                "Missed",
            ).map { rule.onNodeWithContentDescription(it).greyscaleInk() }

        others.forEach { other ->
            val differing = progress.indices.count { progress[it] != other[it] }
            assertThat(differing.toFloat() / progress.size).isGreaterThan(0.02f)
        }
    }

    private fun SemanticsNodeInteraction.greyscaleInk(): List<Boolean> {
        val pixels = captureToImage().toPixelMap()
        return (0 until pixels.width).flatMap { x ->
            (0 until pixels.height).map { y -> pixels[x, y].toGrey() < GREY_INK_THRESHOLD }
        }
    }

    private fun Color.toGrey(): Float = 0.299f * red + 0.587f * green + 0.114f * blue
}

private const val GREY_INK_THRESHOLD = 0.9f
