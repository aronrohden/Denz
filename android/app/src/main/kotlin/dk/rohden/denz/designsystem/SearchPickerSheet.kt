package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dk.rohden.denz.domain.exercise.SearchKey
import dk.rohden.denz.domain.exercise.capSearchText
import dk.rohden.denz.domain.exercise.searchWords

/**
 * One choice out of [options], which can be searched. [footer] follows the options and is told the search text and
 * whether it matches any of them.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchPickerSheet(
    title: String,
    searchLabel: String,
    options: List<PickerOption>,
    onChoose: (String) -> Unit,
    onDismiss: () -> Unit,
    note: String? = null,
    footer: @Composable (query: String, matched: Boolean) -> Unit = { _, _ -> },
) {
    var query by rememberSaveable { mutableStateOf("") }
    val words = searchWords(query)
    val shown = options.filter { item -> SearchKey(item.option.label).let { key -> words.all { it in key } } }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth().imePadding()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 24.dp).semantics { heading() },
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = capSearchText(it) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                label = { Text(searchLabel) },
                singleLine = true,
            )
            if (note != null) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }
            LazyColumn {
                items(shown, key = { it.option.id }) { item ->
                    SheetRow(
                        text = item.option.label,
                        onClick = { onChoose(item.option.id) },
                        enabled = item.enabled,
                        supportingTexts = listOfNotNull(item.supportingText),
                    )
                }
                item { footer(query, shown.isNotEmpty()) }
            }
        }
    }
}
