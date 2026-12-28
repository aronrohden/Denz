package dk.rohden.denz.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListItemInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.collectLatest

private val MaxScrollPerFrame = 20.dp

/** The order of one group that is shown instead of the order of the items. */
private data class LocalOrder(
    val group: String,
    val ids: List<String>,
    /** The items at the drop, which the order replaces until they change. Null during the drag. */
    val droppedOn: List<*>? = null,
)

/**
 * Drag reorder of the items of a lazy list. An item moves only among the items of its group, and nothing is told
 * unless it is dropped somewhere else than where it was.
 */
@Stable
class ReorderState internal constructor(
    private val listState: LazyListState,
    private val haptics: HapticFeedback,
    private val onDrop: (key: String, orderedIds: List<String>) -> Unit,
) {
    internal var draggedKey by mutableStateOf<String?>(null)
        private set
    private var localOrder by mutableStateOf<LocalOrder?>(null)

    // Where the dragged item started and how far the finger has gone since, in the list's viewport.
    private var startTop = 0
    private var slotTop = 0
    private var distance by mutableFloatStateOf(0f)
    private var startIds = emptyList<String>()

    private var items: List<*> = emptyList<Any>()
    private var keys = emptyList<String>()
    private var groups = emptyMap<String, String>()

    /** [items] as they are shown. [group] is null for an item that cannot be dragged. */
    fun <T> ordered(
        items: List<T>,
        key: (T) -> String,
        group: (T) -> String?,
    ): List<T> {
        this.items = items
        keys = items.map(key)
        groups = items.mapNotNull { item -> group(item)?.let { key(item) to it } }.toMap()
        val order = localOrder?.takeIf { it.droppedOn == null || it.droppedOn === items } ?: return items
        val slots = items.indices.filter { group(items[it]) == order.group }
        val places = order.ids.withIndex().associate { it.value to it.index }
        val moved = slots.map { items[it] }.sortedBy { places[key(it)] ?: places.size }
        val shown = items.toMutableList()
        slots.forEachIndexed { index, slot -> shown[slot] = moved[index] }
        return shown
    }

    internal fun start(key: String) {
        val group = groups[key] ?: return
        val item = listState.visible(key) ?: return
        startIds = keys.filter { groups[it] == group }
        startTop = item.offset
        slotTop = item.offset
        distance = 0f
        localOrder = LocalOrder(group, startIds)
        draggedKey = key
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    internal fun drag(by: Float) {
        if (draggedKey == null) return
        distance += by
        settle()
    }

    internal fun drop(key: String) {
        val order = localOrder?.takeIf { draggedKey == key } ?: return
        draggedKey = null
        haptics.performHapticFeedback(HapticFeedbackType.GestureEnd)
        if (order.ids == startIds) {
            localOrder = null
        } else {
            localOrder = order.copy(droppedOn = items)
            onDrop(key, order.ids)
        }
    }

    internal fun cancel(key: String) {
        if (draggedKey != key) return
        draggedKey = null
        localOrder = null
    }

    internal fun reset() {
        draggedKey = null
        localOrder = null
        distance = 0f
    }

    /** How far the dragged item is drawn from its place in the list. */
    internal fun translation(key: String): Float = listState.visible(key)?.let { startTop + distance - it.offset } ?: 0f

    /** Changes places with each neighbour whose middle the middle of the dragged item has passed. */
    internal fun settle() {
        val key = draggedKey ?: return
        val order = localOrder ?: return
        listState.visible(key)?.let { follow(order, key, it) }
    }

    // The list may not be laid out in the latest order yet, so the place of the dragged item is followed from the
    // sizes of the items it passes.
    private fun follow(
        order: LocalOrder,
        key: String,
        item: LazyListItemInfo,
    ) {
        if (listState.isLaidOutIn(order.ids)) slotTop = item.offset
        val middle = startTop + distance + item.size / 2f
        val ids = order.ids.toMutableList()
        var index = ids.indexOf(key)
        val first = listState.firstVisibleItemIndex
        var movesFirst = false
        var passed = passed(ids, index, middle, item.size)
        while (passed != null) {
            val (step, neighbour) = passed
            slotTop += step * neighbour.size
            ids.add(index + step, ids.removeAt(index))
            index += step
            movesFirst = movesFirst || item.index == first || neighbour.index == first
            passed = passed(ids, index, middle, item.size)
        }
        if (ids == order.ids) return
        // The list would otherwise follow its first item to the new place.
        if (movesFirst) listState.requestScrollToItem(first, listState.firstVisibleItemScrollOffset)
        localOrder = order.copy(ids = ids)
    }

    /** The neighbour whose middle [middle] has passed, and the step to its place. */
    private fun passed(
        ids: List<String>,
        index: Int,
        middle: Float,
        size: Int,
    ): Pair<Int, LazyListItemInfo>? {
        val after = ids.getOrNull(index + 1)?.let(listState::visible)
        val before = ids.getOrNull(index - 1)?.let(listState::visible)
        return when {
            after != null && middle > slotTop + size + after.size / 2f -> 1 to after
            before != null && middle < slotTop - before.size / 2f -> -1 to before
            else -> null
        }
    }

    /** The pixels to scroll in the next frame, while the dragged item is held past an end of the list. */
    internal fun edgeScroll(max: Float): Float {
        val key = draggedKey
        val order = localOrder
        val item = key?.let(listState::visible)
        if (order == null || item == null) return 0f
        val layout = listState.layoutInfo
        val top = startTop + distance
        val end = layout.viewportEndOffset - layout.afterContentPadding
        // The group goes on past an edge while there are places to move to, or the place taken is not all in view.
        val past =
            when {
                distance < 0 && (order.ids.first() != key || item.offset < 0) -> {
                    top.coerceAtMost(0f)
                }

                distance > 0 && (order.ids.last() != key || item.offset + item.size > end) -> {
                    (top + item.size - end).coerceAtLeast(0f)
                }

                else -> {
                    0f
                }
            }
        return past.coerceIn(-max, max)
    }
}

private fun LazyListState.visible(key: String): LazyListItemInfo? =
    layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }

private fun LazyListState.isLaidOutIn(ids: List<String>): Boolean =
    layoutInfo.visibleItemsInfo
        .mapNotNull { shown -> ids.indexOf(shown.key).takeIf { it >= 0 } }
        .zipWithNext()
        .all { (first, second) -> first < second }

/** [onDrop] is given the dragged item and the new order of its group. */
@Composable
fun rememberReorderState(
    listState: LazyListState,
    onDrop: (key: String, orderedIds: List<String>) -> Unit,
): ReorderState {
    val haptics = LocalHapticFeedback.current
    val currentOnDrop by rememberUpdatedState(onDrop)
    val state =
        remember(listState, haptics) { ReorderState(listState, haptics) { key, ids -> currentOnDrop(key, ids) } }
    val max = with(LocalDensity.current) { MaxScrollPerFrame.toPx() }
    LaunchedEffect(state) { snapshotFlow { listState.layoutInfo }.collect { state.settle() } }
    LaunchedEffect(state, max) {
        // Frames are only asked for while there is something to scroll.
        snapshotFlow { state.edgeScroll(max) != 0f }.collectLatest { scrolling ->
            while (scrolling) {
                withFrameNanos {}
                listState.scrollBy(state.edgeScroll(max))
            }
        }
    }
    return state
}

/**
 * An item of a list with drag reorder. It is dragged after a long press anywhere on it, and at once on the handle,
 * which [content] places with the modifier it is given.
 */
@Composable
fun LazyItemScope.ReorderableItem(
    state: ReorderState,
    key: String,
    modifier: Modifier = Modifier,
    content: @Composable (handle: Modifier) -> Unit,
) {
    val dragged by remember(state, key) { derivedStateOf { state.draggedKey == key } }
    val placement =
        if (dragged) {
            Modifier
                .zIndex(1f)
                .graphicsLayer { translationY = state.translation(key) }
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        } else {
            Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)
        }
    Box(modifier.then(placement)) {
        Box(Modifier.pointerInput(state, key) { dragToReorder(state, key, afterLongPress = true) }) {
            content(Modifier.pointerInput(state, key) { dragToReorder(state, key, afterLongPress = false) })
        }
    }
}

private suspend fun PointerInputScope.dragToReorder(
    state: ReorderState,
    key: String,
    afterLongPress: Boolean,
) {
    try {
        if (afterLongPress) {
            dragAfterLongPress(state, key)
        } else {
            detectDragGestures(
                onDragStart = { state.start(key) },
                onDragEnd = { state.drop(key) },
                onDragCancel = { state.cancel(key) },
                onDrag = { change: PointerInputChange, amount: Offset ->
                    change.consume()
                    state.drag(amount.y)
                },
            )
        }
    } finally {
        state.cancel(key)
    }
}

// The events of a drag are taken before the children see them, so that a child that can be clicked is not clicked
// when the item is dropped with the finger still on it.
private suspend fun PointerInputScope.dragAfterLongPress(
    state: ReorderState,
    key: String,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    val held = awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
    state.start(key)
    while (state.draggedKey == key) {
        val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == held.id }
        when {
            change == null || change.isConsumed -> {
                state.cancel(key)
            }

            change.changedToUp() -> {
                change.consume()
                state.drop(key)
            }

            else -> {
                state.drag(change.positionChange().y)
                change.consume()
            }
        }
    }
}

/** The handle of a reorderable item, named [label]. */
@Composable
fun DragHandle(
    label: String,
    modifier: Modifier = Modifier,
) {
    // Named as a whole, so that what a screen reader focuses is as large as what can be dragged.
    Box(modifier.size(48.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Icon(
            painter = painterResource(DenzIcons.DragHandle.drawable),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
