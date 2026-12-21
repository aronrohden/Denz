package dk.rohden.denz.profile.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.data.user.DisplayNameResult
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserEdits
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.NameEdits
import dk.rohden.denz.data.user.validateDisplayName
import kotlinx.coroutines.CoroutineScope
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

@HiltViewModel
class ProfileViewModel private constructor(
    private val name: NameEdits,
    observationScope: CoroutineScope? = null,
) : ViewModel() {
    internal constructor(
        user: ProfileUser,
        applicationScope: CoroutineScope,
        observationScope: CoroutineScope? = null,
    ) : this(
        NameEdits(LocalUserWriteQueue(applicationScope), user.observe(), user::setDisplayName),
        observationScope,
    )

    @Inject
    constructor(edits: LocalUserEdits) : this(edits.name)

    private val mutableUiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = mutableUiState.asStateFlow()

    private val lock = Any()

    init {
        (observationScope ?: viewModelScope).launch {
            name.state.collect { publishName() }
        }
    }

    fun saveDisplayName(input: String): DisplayNameResult {
        val result = validateDisplayName(input)
        if (result is DisplayNameResult.Accepted) {
            name.save(result.displayName)
            publishName()
        }
        return result
    }

    private fun publishName() {
        synchronized(lock) {
            val shown = name.state.value
            mutableUiState.value =
                ProfileUiState(shown.value, avatarInitial(shown.value, Locale.getDefault()), nameReady = shown.ready)
        }
    }
}
