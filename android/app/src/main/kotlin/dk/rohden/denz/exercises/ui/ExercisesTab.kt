package dk.rohden.denz.exercises.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import dk.rohden.denz.designsystem.ShowBarsAtContentTop

const val EXERCISES_LIST_TAG = "exercises_list"

/** The exercise library. It has no rows until exercises are stored. */
@Composable
fun ExercisesTab(
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    LazyColumn(
        modifier = modifier.fillMaxSize().testTag(EXERCISES_LIST_TAG),
        state = listState,
        contentPadding = contentPadding,
    ) {}
}
