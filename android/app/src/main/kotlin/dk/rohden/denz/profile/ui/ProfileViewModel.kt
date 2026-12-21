package dk.rohden.denz.profile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

internal interface ProfileUser {
    fun observe(): Flow<LocalUser?>

    suspend fun setDisplayName(displayName: String?)
}

private class RepositoryProfileUser(
    private val repository: LocalUserRepository,
) : ProfileUser {
    override fun observe(): Flow<LocalUser?> = repository.observe()

    override suspend fun setDisplayName(displayName: String?) = repository.setDisplayName(displayName)
}

@HiltViewModel
class ProfileViewModel internal constructor(
    private val user: ProfileUser,
    @ApplicationScope applicationScope: CoroutineScope,
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    @Inject
    constructor(
        repository: LocalUserRepository,
        @ApplicationScope applicationScope: CoroutineScope,
    ) : this(RepositoryProfileUser(repository), applicationScope)

    private val mutableUiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = mutableUiState.asStateFlow()

    private val lock = Any()
    private val writes = Channel<String?>(Channel.UNLIMITED)
    private var storedName: String? = null
    private var pendingWrites = 0

    init {
        (observationScope ?: viewModelScope).launch {
            user.observe().collect { stored ->
                synchronized(lock) {
                    storedName = stored?.displayName
                    if (pendingWrites == 0) show(storedName)
                }
            }
        }
        applicationScope.launch {
            for (displayName in writes) write(displayName)
        }
    }

    fun saveDisplayName(input: String): DisplayNameResult {
        val result = validateDisplayName(input)
        if (result is DisplayNameResult.Accepted) {
            synchronized(lock) {
                pendingWrites += 1
                show(result.displayName)
            }
            writes.trySend(result.displayName)
        }
        return result
    }

    override fun onCleared() {
        writes.close()
    }

    private suspend fun write(displayName: String?) {
        val written =
            try {
                user.setDisplayName(displayName)
                true
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                false
            }
        synchronized(lock) {
            if (written) storedName = displayName
            pendingWrites -= 1
            if (pendingWrites == 0) show(storedName)
        }
    }

    private fun show(displayName: String?) {
        mutableUiState.value = ProfileUiState(displayName, avatarInitial(displayName, Locale.getDefault()))
    }
}
