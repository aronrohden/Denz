package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.theme.DenzMotion
import dk.rohden.denz.schedule.ui.MissedPrompt

private const val ACTIVE_WORKOUT_KEY = "active_workout"
private const val REVIEW_KEY = "review_"
private const val EMPTY_KEY = "empty_current"
private const val MISSED_KEY = "missed_"
private const val WORKOUT_KEY = "workout_"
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
        val current = uiState.current as? CurrentState.Loaded ?: return@LazyColumn
        current.activeWorkout?.let { workout ->
            item(key = ACTIVE_WORKOUT_KEY, contentType = ACTIVE_WORKOUT_KEY) {
                ActiveWorkoutCard(workout, workoutActions, Modifier.cardMotion(this))
            }
        }
        items(current.reviewNotes, key = { REVIEW_KEY + it.workoutId }, contentType = { REVIEW_KEY }) { review ->
            ReviewNote(review, workoutActions, Modifier.cardMotion(this))
        }
        if (current.noActiveProgram) {
            item(key = EMPTY_KEY, contentType = EMPTY_KEY) {
                EmptyCurrent(workoutActions.onGoToPrograms, Modifier.cardMotion(this))
            }
        }
        items(current.standaloneMissed, key = { MISSED_KEY + it.programId }, contentType = { MISSED_KEY }) { prompt ->
            MissedPrompt(
                model = prompt,
                onPush = workoutActions.schedule.onMissedPush,
                onSkip = workoutActions.schedule.onMissedSkip,
                onPickUpTheSlack = workoutActions.schedule.onPickUpTheSlack,
                modifier = Modifier.cardMotion(this).padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }
        // One list, so that a card which moves from next up to today keeps its item.
        items(
            current.todayCards + listOfNotNull(current.nextUp),
            key = { WORKOUT_KEY + it.key },
            contentType = { WORKOUT_KEY },
        ) { card ->
            WorkoutCard(card, uiState.starting, workoutActions, Modifier.cardMotion(this))
        }
        otherCards(current.otherCards, onSetWelcome, onWelcomeLater)
    }
}

private fun LazyListScope.otherCards(
    cards: List<OtherCard>,
    onSetWelcome: () -> Unit,
    onWelcomeLater: () -> Unit,
) {
    cards.forEach { card ->
        when (card) {
            OtherCard.Welcome -> {
                item(key = WELCOME_CARD_KEY, contentType = WELCOME_CARD_KEY) {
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

private fun Modifier.cardMotion(scope: LazyItemScope): Modifier =
    with(scope) {
        animateItem(fadeInSpec = DenzMotion.ComponentFloat, fadeOutSpec = DenzMotion.ComponentFloat)
    }
