package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isGreaterThanOrEqualTo
import assertk.assertions.isLessThan
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.startsWith
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.domain.exercise.ExerciseName
import dk.rohden.denz.domain.exercise.ExerciseNames
import dk.rohden.denz.domain.exercise.NameWords
import dk.rohden.denz.domain.exercise.NamedOption
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

private val WORDS = NameWords("Weighted", "Assisted", emptyMap())

private fun named(
    movement: String,
    variations: List<String>,
    equipment: String,
    convention: Known = Known.TOTAL_INCL_BAR,
    showInName: Boolean = true,
): ExerciseName =
    ExerciseNames.name(
        variations,
        movement,
        TrackingType.Known.REPS_WEIGHT,
        WORDS,
        NamedOption("option", equipment, showInName, convention),
    )

private val INCLINE = named("Chest Press", listOf("Incline"), "Dumbbell", Known.PER_HAND)

@RunWith(RobolectricTestRunner::class)
class ExerciseTitleTest {
    @get:Rule
    val rule = createComposeRule()

    private fun show(content: @Composable () -> Unit) = rule.setContent { DenzTheme { content() } }

    private fun layoutOf(text: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        rule
            .onNodeWithText(text, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { read -> read(layouts) }
        return layouts.single()
    }

    private fun assertWhole(text: String) {
        val layout = layoutOf(text)
        assertThat(layout.didOverflowHeight, name = text).isFalse()
        assertThat((0 until layout.lineCount).any(layout::isLineEllipsized), name = text).isFalse()
        assertThat(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true), name = text).isEqualTo(text.length)
    }

    @Composable
    private fun Titles(vararg names: ExerciseName) =
        Column(Modifier.width(360.dp)) { names.forEach { ExerciseTitle(it) } }

    @Test
    fun aScreenReaderReadsTheFullNameAsOneText() {
        show { Titles(INCLINE) }

        val node = rule.onNodeWithContentDescription("Incline Dumbbell Chest Press").assertIsDisplayed()
        node.assertHasNoClickAction()
        val config = node.fetchSemanticsNode().config
        assertThat(config.getOrNull(SemanticsProperties.Role)).isNull()
        assertThat(config.getOrNull(SemanticsProperties.Text)).isNull()
        assertThat(node.fetchSemanticsNode().children.size).isEqualTo(0)
    }

    @Test
    fun theSetupLineIsAboveTheMoreProminentMovementInTheNormalTextColour() {
        var onSurface = Color.Unspecified
        var bodySize = 0f
        show {
            onSurface = MaterialTheme.colorScheme.onSurface
            bodySize = MaterialTheme.typography.bodyLarge.fontSize.value
            TitleTexts(INCLINE)
        }

        val setup = layoutOf("Incline Dumbbell").layoutInput.style
        val movement = layoutOf("Chest Press").layoutInput.style
        assertThat(rule.topOf("Incline Dumbbell")).isLessThan(rule.topOf("Chest Press"))
        assertThat(setup.color).isEqualTo(onSurface)
        assertThat(movement.color).isEqualTo(onSurface)
        assertThat(setup.fontSize.value).isGreaterThanOrEqualTo(bodySize)
        assertThat(movement.fontSize.value).isGreaterThan(setup.fontSize.value)
        assertThat(movement.fontWeight!!.weight).isGreaterThan(setup.fontWeight!!.weight)
    }

    @Test
    fun equipmentThatIsNotInTheNameIsStillShown() {
        val pullUp = named("Pull-Up", emptyList(), "Bodyweight", Known.BODYWEIGHT, showInName = false)
        show { TitleTexts(pullUp) }

        assertThat(rule.topOf("Bodyweight")).isLessThan(rule.topOf("Pull-Up"))
    }

    @Test
    fun longNamesAtTwiceTheFontSizeWrapAndAreNotCut() {
        RuntimeEnvironment.setFontScale(2f)
        val long = named("Row", listOf("Seated", "Single-Arm"), "Resistance Band", Known.ASSISTED)
        show { TitleTexts(long, width = 240) }

        assertWhole("Seated Single-Arm Assisted Resistance Band")
        assertWhole("Row")
        assertThat(layoutOf("Seated Single-Arm Assisted Resistance Band").lineCount).isGreaterThan(1)
    }

    @Test
    fun whereOnlyOneLineFitsTheFullNameIsShortenedAtItsEnd() {
        show { ExerciseNameLine(INCLINE, Modifier.width(170.dp)) }

        val layout = layoutOf(INCLINE.full)
        assertThat(layout.lineCount).isEqualTo(1)
        assertThat(layout.isLineEllipsized(0)).isTrue()
        assertThat(INCLINE.full.substring(0, layout.getLineEnd(0, visibleEnd = true))).startsWith("Incline Dumbbell")
    }

    @Composable
    private fun TitleTexts(
        name: ExerciseName,
        width: Int = 360,
    ) = Column(Modifier.width(width.dp)) { ExerciseTitle(name) }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.topOf(text: String): Float =
    onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
