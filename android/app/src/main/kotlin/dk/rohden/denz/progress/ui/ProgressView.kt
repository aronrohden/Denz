package dk.rohden.denz.progress.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.cappedContentWidth
import dk.rohden.denz.domain.progress.ProgressLink

private const val FIRST_USE_KEY = "first_use"

@Composable
fun ProgressView(
    uiState: ProgressUiState,
    contentPadding: PaddingValues,
    onOpenMuscleGroup: (String) -> Unit,
    modifier: Modifier = Modifier,
    onOpenLink: (ProgressLink) -> Unit = {},
    onOpenAllExercises: () -> Unit = {},
    slots: ProgressSlots = ProgressSlots(),
    onDismissMilestone: (MilestoneCardModel) -> Unit = {},
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = contentPadding,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (uiState.firstUse) {
            item(key = FIRST_USE_KEY) {
                Text(
                    text = stringResource(R.string.progress_first_use),
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.cappedContentWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                )
            }
        }
        items(uiState.shown, key = { it.section.name }, contentType = { it.section }) { model ->
            Box(Modifier.cappedContentWidth().fillMaxWidth()) {
                when (model) {
                    is ThisWeekModel -> ThisWeekSection(model, onOpenMuscleGroup)
                    is TrendsModel -> TrendsSection(model, onOpenLink, onOpenAllExercises)
                    is HighlightsModel -> HighlightsSection(model, onOpenLink)
                    is FunModel -> FunSection(model, onDismissMilestone)
                    is SlotModel -> slots[model.section]?.content?.invoke(onOpenLink)
                }
            }
        }
    }
}
