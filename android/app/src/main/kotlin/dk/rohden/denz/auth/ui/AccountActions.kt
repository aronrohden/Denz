package dk.rohden.denz.auth.ui

import androidx.compose.runtime.Immutable

/** What the account section, its prompts and its messages can ask for. */
@Immutable
data class AccountActions(
    val signIn: () -> Unit = {},
    val signOut: () -> Unit = {},
    val retry: () -> Unit = {},
    val messageHandled: (Long) -> Unit = {},
    val useCloudData: () -> Unit = {},
    val useWithThisAccount: () -> Unit = {},
    val staySignedOut: () -> Unit = {},
)
