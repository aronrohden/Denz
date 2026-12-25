package dk.rohden.denz.testing

import dk.rohden.denz.data.network.NetworkMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

internal class FakeNetworkMonitor : NetworkMonitor {
    private val state = MutableStateFlow(true)

    var online: Boolean
        get() = state.value
        set(value) {
            state.value = value
        }

    @Volatile
    var failNextCheck = false

    override fun isOnline(): Boolean {
        if (failNextCheck) {
            failNextCheck = false
            error("The network state cannot be read")
        }
        return online
    }

    override fun observe(): Flow<Boolean> = state
}
