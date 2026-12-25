package dk.rohden.denz.testing

import dk.rohden.denz.profile.ui.ProfileSync
import dk.rohden.denz.sync.data.SyncStatus
import kotlinx.coroutines.flow.MutableStateFlow

internal class FakeProfileSync(
    initial: SyncStatus = SyncStatus.Hidden,
) : ProfileSync {
    override val status = MutableStateFlow(initial)
    var retries = 0

    override suspend fun tryAgain() {
        retries++
    }
}
