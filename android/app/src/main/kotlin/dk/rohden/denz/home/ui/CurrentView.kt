package dk.rohden.denz.home.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dk.rohden.denz.designsystem.ShowBarsAtContentTop
import dk.rohden.denz.designsystem.theme.DenzMotion

private const val WORKOUT_ENTRY_KEY = "workout_entry"
private const val WELCOME_CARD_KEY = "welcome_card"

@Composable
internal fun CurrentView(
    otherCards: List<OtherCard>,
    onSetWelcome: () -> Unit,
    onWelcomeLater: () -> Unit,
    contentPadding: PaddingValues,
    modifier: Modifier = Modifier,
    workoutEntry: (@Composable () -> Unit)? = null,
) {
    val listState = rememberLazyListState()
    ShowBarsAtContentTop(listState)
    LazyColumn(modifier = modifier.fillMaxSize(), state = listState, contentPadding = contentPadding) {
        if (workoutEntry != null) item(key = WORKOUT_ENTRY_KEY) { workoutEntry() }
        otherCards.forEach { card ->
            when (card) {
                OtherCard.Welcome -> {
                    item(key = WELCOME_CARD_KEY) {
                        WelcomeCard(
                            onSet = onSetWelcome,
                            onLater = onWelcomeLater,
                            modifier =
                                Modifier.animateItem(
                                    fadeInSpec = DenzMotion.ComponentFloat,
                                    fadeOutSpec = DenzMotion.ComponentFloat,
                                ),
                        )
                    }
                }
            }
        }
    }
}
