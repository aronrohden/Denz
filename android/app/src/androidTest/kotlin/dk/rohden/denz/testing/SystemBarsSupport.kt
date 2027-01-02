package dk.rohden.denz.testing

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEmpty

private const val MAX_SWIPES_TO_END = 30

private val keyNode =
    SemanticsMatcher.keyIsDefined(SemanticsProperties.Text) or
        SemanticsMatcher.keyIsDefined(SemanticsProperties.ContentDescription) or
        hasClickAction()

// Home's pager scrolls sideways around the content, which is not the content's own scrolling.
private val verticalList =
    hasScrollAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

private val fixedKeyNode = keyNode and !hasAnyAncestor(hasScrollAction())

fun string(
    @StringRes id: Int,
): String = ApplicationProvider.getApplicationContext<Context>().getString(id)

fun isGestureNavigation(): Boolean = navigationMode() == "2"

fun isThreeButtonNavigation(): Boolean = navigationMode() == "0"

private fun navigationMode(): String = shell("settings get secure navigation_mode")

fun ComponentActivity.hasDisplayCutout(): Boolean =
    rootInsets().getInsets(WindowInsetsCompat.Type.displayCutout()) != Insets.NONE

fun ComponentActivity.hasNavigationBarOnASide(): Boolean =
    rootInsets().getInsets(WindowInsetsCompat.Type.navigationBars()).let { it.left > 0 || it.right > 0 }

private fun ComponentActivity.rootInsets(): WindowInsetsCompat = ViewCompat.getRootWindowInsets(window.decorView)!!

/**
 * Asserts that the shown screen keeps its text, icons and touch targets out of the system bar and cutout
 * insets: every shown node outside the scrolling content together with the first content row at rest, and
 * again with the last content row once the content is scrolled to its end (which hides the bottom bar).
 * The content is scrolled back to its top afterwards. The content can be empty, as Home's is when no card applies.
 */
fun AndroidComposeTestRule<*, out ComponentActivity>.assertScreenClearOfSystemBarsAndCutout() {
    val safeArea = runOnIdle { activity.safeArea() }
    val list = onNode(verticalList)
    val firstRow = list.rows().minByOrNull { it.boundsInWindow.top }
    val outside = (fixedKeyNodes() + listOfNotNull(firstRow)).outsideOf(safeArea).toMutableList()
    repeat(MAX_SWIPES_TO_END) {
        if (!list.fetchSemanticsNode().isScrolledToEnd()) list.performTouchInput { swipeUp() }
    }
    waitForIdle()
    val lastRow = list.rows().maxByOrNull { it.boundsInWindow.bottom }
    outside += (fixedKeyNodes() + listOfNotNull(lastRow)).outsideOf(safeArea)
    if (firstRow != null) list.performScrollToIndex(0)
    waitForIdle()

    assertThat(outside, name = "nodes outside the safe area $safeArea").isEmpty()
}

// Lazy lists reuse row slots, so their children are not in index order.
private fun SemanticsNodeInteraction.rows(): List<SemanticsNode> =
    onChildren().fetchSemanticsNodes().filterNot { it.boundsInWindow.isEmpty }

private fun AndroidComposeTestRule<*, *>.fixedKeyNodes(): List<SemanticsNode> =
    onAllNodes(fixedKeyNode, useUnmergedTree = true).fetchSemanticsNodes()

private fun List<SemanticsNode>.outsideOf(safeArea: Rect): List<String> =
    filterNot { it.boundsInWindow.isEmpty || safeArea.contains(it.boundsInWindow) }.map { it.describe() }

private fun ComponentActivity.safeArea(): Rect {
    val decor = window.decorView
    val insets = rootInsets().getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
    return Rect(
        insets.left.toFloat(),
        insets.top.toFloat(),
        (decor.width - insets.right).toFloat(),
        (decor.height - insets.bottom).toFloat(),
    )
}

private fun Rect.contains(other: Rect): Boolean =
    other.left >= left && other.top >= top && other.right <= right && other.bottom <= bottom

private fun SemanticsNode.isScrolledToEnd(): Boolean {
    val range = config[SemanticsProperties.VerticalScrollAxisRange]
    return range.value() >= range.maxValue()
}

private fun SemanticsNode.describe(): String {
    val label =
        config.getOrNull(SemanticsProperties.Text)?.joinToString()
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
            ?: "node $id"
    return "$label at $boundsInWindow"
}

internal fun shell(command: String): String =
    ParcelFileDescriptor
        .AutoCloseInputStream(InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command))
        .bufferedReader()
        .use { it.readText() }
        .trim()
