package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val LIST = "list"

/** Drag reorder with injected pointer input. Items are named after their group and place. */
@RunWith(RobolectricTestRunner::class)
class ReorderableLazyListTest {
    @get:Rule
    val rule = createComposeRule()

    private var items by mutableStateOf(listOf("a1", "a2", "a3", "b1", "b2"))
    private val drops = mutableListOf<Pair<String, List<String>>>()
    private val haptics = mutableListOf<HapticFeedbackType>()
    private val listState = LazyListState()
    private var shown = emptyList<String>()

    private fun show(height: Int = 600) {
        val recorded =
            object : HapticFeedback {
                override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                    haptics += hapticFeedbackType
                }
            }
        rule.setContent {
            CompositionLocalProvider(LocalHapticFeedback provides recorded) {
                val state = rememberReorderState(listState) { key, ids -> drops += key to ids }
                // A value of this composition, so that the list is composed again when the order changes.
                val ordered = state.ordered(items, { it }) { it.take(1) }
                shown = ordered
                LazyColumn(Modifier.fillMaxWidth().height(height.dp).testTag(LIST), state = listState) {
                    items(ordered, key = { it }) { item ->
                        ReorderableItem(state, item) { handle ->
                            Row(Modifier.fillMaxWidth().height(60.dp)) {
                                DragHandle("handle $item", handle)
                                Text(item)
                            }
                        }
                    }
                }
            }
        }
    }

    // Each row is 60 dp high, which is as many pixels here.
    private fun dragHandle(
        item: String,
        by: Float,
    ) {
        rule.onNodeWithContentDescription("handle $item").performTouchInput {
            down(center)
            moveBy(Offset(0f, by / 2))
            moveBy(Offset(0f, by / 2))
            up()
        }
        rule.waitForIdle()
    }

    @Test
    fun anItemDraggedByItsHandleIsDroppedWhereItIsAndTheDropIsToldOnce() {
        show()

        dragHandle("a3", -150f)

        assertThat(drops).containsExactly("a3" to listOf("a3", "a1", "a2"))
        assertThat(shown).containsExactly("a3", "a1", "a2", "b1", "b2")
        assertThat(haptics).containsExactly(HapticFeedbackType.LongPress, HapticFeedbackType.GestureEnd)
    }

    @Test
    fun theDroppedOrderStaysUntilTheItemsChange() {
        show()
        dragHandle("a1", 90f)
        assertThat(shown).containsExactly("a2", "a1", "a3", "b1", "b2")

        items = items + "b3"
        rule.waitForIdle()

        assertThat(shown).containsExactly("a1", "a2", "a3", "b1", "b2", "b3")
    }

    @Test
    fun anItemIsDraggedAfterALongPressAnywhereOnIt() {
        show()

        rule.onNodeWithText("a1").performTouchInput {
            down(center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveBy(Offset(0f, 70f))
            up()
        }
        rule.waitForIdle()

        assertThat(drops).containsExactly("a1" to listOf("a2", "a1", "a3"))
    }

    @Test
    fun aMoveWithoutALongPressBesideTheHandleDragsNothing() {
        show()

        rule.onNodeWithText("a1").performTouchInput {
            down(center)
            moveBy(Offset(0f, 70f))
            up()
        }
        rule.waitForIdle()

        assertThat(drops).isEmpty()
        assertThat(haptics).isEmpty()
    }

    @Test
    fun anItemCannotLeaveItsGroup() {
        show()

        dragHandle("a1", 400f)

        assertThat(drops).containsExactly("a1" to listOf("a2", "a3", "a1"))
        assertThat(shown).containsExactly("a2", "a3", "a1", "b1", "b2")
    }

    @Test
    fun aDropAtTheStartingPlaceTellsNothing() {
        show()

        rule.onNodeWithContentDescription("handle a2").performTouchInput {
            down(center)
            moveBy(Offset(0f, -80f))
            moveBy(Offset(0f, 80f))
            up()
        }
        rule.waitForIdle()

        assertThat(drops).isEmpty()
        assertThat(shown).containsExactly("a1", "a2", "a3", "b1", "b2")
    }

    @Test
    fun aCancelledDragTakesTheOrderBack() {
        show()

        rule.onNodeWithContentDescription("handle a1").performTouchInput {
            down(center)
            moveBy(Offset(0f, 90f))
            cancel()
        }
        rule.waitForIdle()

        assertThat(drops).isEmpty()
        assertThat(shown).containsExactly("a1", "a2", "a3", "b1", "b2")
    }

    @Test
    fun aDragHeldPastTheEndOfTheListScrollsIt() {
        items = (1..30).map { "a$it" }
        show(height = 300)

        rule.onNodeWithContentDescription("handle a1").performTouchInput {
            down(center)
            moveBy(Offset(0f, 150f))
            moveBy(Offset(0f, 150f))
        }
        rule.mainClock.advanceTimeUntil(10_000) { !listState.canScrollForward }
        rule.onNodeWithTag(LIST).performTouchInput { up() }
        rule.waitForIdle()

        assertThat(listState.firstVisibleItemIndex).isGreaterThan(20)
        val (key, order) = drops.single()
        assertThat(key).isEqualTo("a1")
        assertThat(order.indexOf("a1")).isGreaterThan(27)
        rule.onNode(hasContentDescription("handle a1")).assertExists()
    }
}
