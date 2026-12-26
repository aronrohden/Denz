package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.DenzIconButton
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.DenzScaffold
import dk.rohden.denz.designsystem.PinnedActionBar
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import java.text.Collator

/** A list of master data items with a pinned action that adds one. */
@Composable
internal fun <T> ManagementScreen(
    title: String,
    addLabel: String,
    items: List<T>,
    itemKey: (T) -> String,
    onNavigateUp: () -> Unit,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
    row: @Composable (T) -> Unit,
) {
    DenzScaffold(
        title = title,
        modifier = modifier,
        navigationIcon = { NavigateUpButton(onNavigateUp) },
        pinnedActions = {
            PinnedActionBar {
                Button(onClick = onAdd) { Text(addLabel) }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            val listState = rememberLazyListState()
            ShowBarsAtContentTop(listState)
            LazyColumn(
                modifier = Modifier.cappedContentWidth().align(Alignment.TopCenter),
                state = listState,
                contentPadding = padding,
            ) {
                items(items, key = itemKey, contentType = { "item" }) { row(it) }
            }
        }
    }
}

/** [description] replaces what a screen reader reads, where the shown text is not enough. */
@Composable
internal fun ManagementRow(
    name: String,
    onClick: () -> Unit,
    supportingText: String? = null,
    description: String? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { if (description != null) contentDescription = description }
            .heightIn(min = 48.dp)
            .padding(horizontal = 24.dp, vertical = 12.dp),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (supportingText != null) {
            Text(
                text = supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
internal fun NavigateUpButton(onNavigateUp: () -> Unit) {
    DenzIconButton(
        icon = DenzIcons.NavigateUp.drawable,
        label = stringResource(R.string.action_navigate_up),
        onClick = onNavigateUp,
    )
}

/** In the alphabetical order of the current language. */
internal fun <T> List<T>.sortedByName(name: (T) -> String): List<T> {
    val collator = Collator.getInstance()
    return sortedWith { first, second -> collator.compare(name(first), name(second)) }
}
