package dk.rohden.denz.profile.ui

import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.sync.data.SyncStatusRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

internal interface ProfileSync {
    val status: StateFlow<SyncStatus>

    suspend fun tryAgain()
}

internal class RepositoryProfileSync(
    private val repository: SyncStatusRepository,
) : ProfileSync {
    override val status = repository.status

    override suspend fun tryAgain() = repository.tryAgain()
}

/** For a Profile without an account to sync. */
internal object NoProfileSync : ProfileSync {
    override val status: StateFlow<SyncStatus> = MutableStateFlow(SyncStatus.Hidden)

    override suspend fun tryAgain() = Unit
}
