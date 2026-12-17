package dk.rohden.denz.designsystem

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R

private const val PLACEHOLDER_ROW_COUNT = 40

@Composable
fun PlaceholderList(
    notice: String,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    LazyColumn(modifier = modifier.fillMaxWidth(), state = listState, contentPadding = contentPadding) {
        item { PlaceholderText(notice) }
        items(PLACEHOLDER_ROW_COUNT) { index ->
            PlaceholderText(stringResource(R.string.placeholder_row, index + 1))
        }
    }
}

@Composable
private fun PlaceholderText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
    )
}
