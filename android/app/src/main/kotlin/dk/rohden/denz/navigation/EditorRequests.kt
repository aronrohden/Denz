package dk.rohden.denz.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry

/** Calls [handle] once with the id that a closed editor left for [opener] under [key]. */
@Composable
internal fun RequestFromEditor(
    opener: NavBackStackEntry,
    key: String,
    handle: (String) -> Unit,
) {
    val currentHandle by rememberUpdatedState(handle)
    val id by
        remember(opener, key) { opener.savedStateHandle.getStateFlow<String?>(key, null) }
            .collectAsStateWithLifecycle()
    LaunchedEffect(id) {
        id?.let {
            opener.savedStateHandle[key] = null
            currentHandle(it)
        }
    }
}
