package dk.rohden.denz.auth.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.atomic.AtomicLong

/** What [AccountRepository] and its sign-in share. */
internal class AccountStatus {
    val state = MutableStateFlow<AccountState>(AccountState.Loading)
    val message = MutableStateFlow<AccountState.Message?>(null)

    // Serialises the calls to the sign-in component. Storing a sign-out never waits for it.
    val authMutex = Mutex()

    private val messageIds = AtomicLong()

    fun post(kind: AccountState.MessageKind) {
        message.value = AccountState.Message(messageIds.incrementAndGet(), kind)
    }

    fun messageHandled(id: Long) {
        message.update { if (it?.id == id) null else it }
    }
}
