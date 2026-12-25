package dk.rohden.denz.auth.ui

import androidx.compose.runtime.Immutable

/** What happens to the local data on sign-out. */
enum class SignOutChoice {
    Keep,
    Remove,
}

/** What the account section, its prompts and its messages can ask for. */
@Immutable
data class AccountActions(
    val signIn: () -> Unit = {},
    val signOut: () -> Unit = {},
    val chooseSignOut: (SignOutChoice) -> Unit = {},
    val confirmSignOut: () -> Unit = {},
    val cancelSignOut: () -> Unit = {},
    val retry: () -> Unit = {},
    val messageHandled: (Long) -> Unit = {},
    val useCloudData: () -> Unit = {},
    val useWithThisAccount: () -> Unit = {},
    val staySignedOut: () -> Unit = {},
    val deleteAccount: () -> Unit = {},
    val continueDeletion: () -> Unit = {},
    val retryDeletion: () -> Unit = {},
)
