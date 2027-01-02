package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.theme.DenzMotion

private const val ACTIVE_WORKOUT_KEY = "active_workout"
private const val REVIEW_KEY = "review_"
private const val WELCOME_CARD_KEY = "welcome_card"

@Composable
internal fun CurrentView(
    uiState: HomeUiState,
    workoutActions: HomeWorkoutActions,
    onSetWelcome: () -> Unit,
    onWelcomeLater: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    // A list keeps its first item in place, which at the top would leave a card that appears above it out of sight.
    SideEffect {
        if (listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) {
            listState.requestScrollToItem(0)
        }
    }
    LazyColumn(modifier = modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        uiState.activeWorkout?.let { workout ->
            item(key = ACTIVE_WORKOUT_KEY) { ActiveWorkoutCard(workout, workoutActions, Modifier.cardMotion(this)) }
        }
        items(uiState.reviewNotes, key = { REVIEW_KEY + it.workoutId }) { review ->
            ReviewNote(review, workoutActions, Modifier.cardMotion(this))
        }
        uiState.otherCards.forEach { card ->
            when (card) {
                OtherCard.Welcome -> {
                    item(key = WELCOME_CARD_KEY) {
                        WelcomeCard(
                            onSet = onSetWelcome,
                            onLater = onWelcomeLater,
                            modifier = Modifier.cardMotion(this),
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.cardMotion(scope: LazyItemScope): Modifier =
    with(scope) {
        animateItem(fadeInSpec = DenzMotion.ComponentFloat, fadeOutSpec = DenzMotion.ComponentFloat)
    }
