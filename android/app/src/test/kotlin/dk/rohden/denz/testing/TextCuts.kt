package dk.rohden.denz.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.text.TextLayoutResult
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue

/** Asserts that the text is longer than it is given room for, and ends in an ellipsis on line [lines]. */
internal fun SemanticsNodeInteraction.assertIsCutAfterLines(lines: Int) {
    val layouts = mutableListOf<TextLayoutResult>()
    fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(layouts)
    val layout = layouts.single()
    assertThat(layout.lineCount).isEqualTo(lines)
    assertThat(layout.isLineEllipsized(lines - 1)).isTrue()
}
