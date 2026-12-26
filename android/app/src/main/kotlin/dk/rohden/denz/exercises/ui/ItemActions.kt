package dk.rohden.denz.exercises.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import dk.rohden.denz.R
import dk.rohden.denz.data.masterdata.ArchivableItems
import dk.rohden.denz.data.masterdata.unlessWriteFails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

private const val SHOW_ARCHIVED = "show_archived"

/** What a management list needs for its row actions. */
@Immutable
data class ItemListState(
    val showArchived: Boolean = false,
    val usedIds: Set<String> = emptySet(),
    val prompts: Prompts = Prompts(),
)

/** What can be done with the items of a list. */
@Immutable
data class ItemCallbacks(
    val onShowArchivedChange: (Boolean) -> Unit = {},
    val onArchive: (id: String, name: String) -> Unit = { _, _ -> },
    val onRestore: (String) -> Unit = {},
    val onDelete: (id: String, name: String) -> Unit = { _, _ -> },
    val onUndo: (Long) -> Unit = {},
    val onUndoPromptDismiss: (Long) -> Unit = {},
    val onArchiveInstead: (Long) -> Unit = {},
    val onRefusalDismiss: (Long) -> Unit = {},
    /** Null where the items cannot be shared. */
    val onShare: ((String) -> Unit)? = null,
)

/** What the menu of one row offers. Delete is left out, with the reason, while the item is in use. */
internal data class RowActions(
    val archived: Boolean,
    val canDelete: Boolean,
    val onArchive: () -> Unit,
    val onRestore: () -> Unit,
    val onDelete: () -> Unit,
    val onShare: (() -> Unit)? = null,
)

internal fun ItemCallbacks.rowActions(
    id: String,
    name: String,
    archived: Boolean,
    used: Boolean,
    shareable: Boolean = false,
) = RowActions(
    archived = archived,
    canDelete = !used,
    onArchive = { onArchive(id, name) },
    onRestore = { onRestore(id) },
    onDelete = { onDelete(id, name) },
    onShare = onShare?.takeIf { shareable }?.let { share -> { share(id) } },
)

/** Archive, restore, delete and undo for one management list. */
class ItemActions internal constructor(
    private val savedState: SavedStateHandle,
    private val items: ArchivableItems,
    private val scope: CoroutineScope,
) {
    private val prompts = RemovalPrompts()

    internal val state: Flow<ItemListState> =
        combine(
            savedState.getStateFlow(SHOW_ARCHIVED, false),
            items.observeUsedIds(),
            prompts.state,
            ::ItemListState,
        )

    val callbacks =
        ItemCallbacks(
            onShowArchivedChange = { savedState[SHOW_ARCHIVED] = it },
            onArchive = ::archive,
            onRestore = { items.setArchived(it, false) },
            onDelete = ::delete,
            onUndo = prompts::undo,
            onUndoPromptDismiss = { prompts.undoHandled(it) },
            onArchiveInstead = prompts::archiveInstead,
            onRefusalDismiss = { prompts.refusalHandled(it) },
        )

    private fun archive(
        id: String,
        name: String,
    ) {
        items.setArchived(id, true)
        prompts.offerUndo(R.string.item_archived, name) { items.setArchived(id, false) }
    }

    private fun delete(
        id: String,
        name: String,
    ) {
        scope.launch {
            when (unlessWriteFails { items.delete(id) }) {
                true -> prompts.offerUndo(R.string.item_deleted, name) { items.restore(id) }
                false -> prompts.refuse { archive(id, name) }
                null -> Unit
            }
        }
    }
}
