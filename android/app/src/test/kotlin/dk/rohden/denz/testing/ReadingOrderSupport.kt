package dk.rohden.denz.testing

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/** Nodes in assistive-technology reading order: tree order, traversal groups sorted by traversal index. */
fun SemanticsNode.inReadingOrder(): List<SemanticsNode> {
    val ordered =
        if (config.getOrNull(SemanticsProperties.IsTraversalGroup) == true) {
            children.sortedBy { it.config.getOrNull(SemanticsProperties.TraversalIndex) ?: 0f }
        } else {
            children
        }
    return listOf(this) + ordered.flatMap { it.inReadingOrder() }
}

fun SemanticsNode.isControlOrHeading(): Boolean =
    config.contains(SemanticsActions.OnClick) || config.contains(SemanticsProperties.Heading)
