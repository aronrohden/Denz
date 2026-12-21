package dk.rohden.denz.testing

import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.profile.ui.ProfileUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

internal class FakeProfileUser(
    displayName: String? = null,
) : ProfileUser {
    private val user = MutableStateFlow<LocalUser?>(LocalUser("local-user", displayName))
    val writes = mutableListOf<String?>()
    var failure: Exception? = null
    var gate: CompletableDeferred<Unit>? = null

    override fun observe(): Flow<LocalUser?> = user

    override suspend fun setDisplayName(displayName: String?) {
        writes += displayName
        gate?.await()
        failure?.let { throw it }
        user.value = LocalUser("local-user", displayName)
    }

    fun changeElsewhere(displayName: String?) {
        user.value = LocalUser("local-user", displayName)
    }
}
