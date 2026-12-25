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
    data class Deleting(
        val waitingFor: WaitingFor = WaitingFor.None,
    ) : AccountState

    enum class WaitingFor {
        /** Nothing: it is under way. */
        None,
        Connection,
        SignIn,

        /** It failed in a way that only trying again can change. */
        Error,
    }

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
        DeletionOffline,
        DeletionDifferentAccount,
        DeletionFailed,
        AccountDeleted,
        DeletedElsewhere,
        SignInToDeletedAccount,
    }
}
