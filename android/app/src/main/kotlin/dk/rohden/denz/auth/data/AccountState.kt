package dk.rohden.denz.auth.data

sealed interface AccountState {
    /** The stored account link is not read yet. */
    data object Loading : AccountState

    data object SignedOut : AccountState

    data object SigningIn : AccountState

    data class Deciding(
        val prompt: Prompt,
    ) : AccountState

    data class SignedIn(
        val username: String?,
    ) : AccountState

    data class SignInAgain(
        val username: String?,
    ) : AccountState

    /** Only while local data is being removed. */
    data object SigningOut : AccountState

    /** A deletion of the account has started and cannot be cancelled. */
    data object Deleting : AccountState

    enum class Prompt {
        CloudOrStay,
        UseOtherAccountData,
    }

    /** Pending until the screen reports it shown. */
    data class Message(
        val id: Long,
        val kind: MessageKind,
    )

    enum class MessageKind {
        Offline,
        CloudUnavailable,
        Failed,
        RemovalPending,
        SignOutFailed,
        DifferentAccount,
    }
}
