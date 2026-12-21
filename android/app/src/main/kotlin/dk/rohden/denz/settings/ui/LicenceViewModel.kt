package dk.rohden.denz.settings.ui

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.lifecycle.HiltViewModel
import dk.rohden.denz.settings.data.LicencesRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

@Immutable
data class LicenceUiState(
    val componentName: String = "",
    val paragraphs: List<String> = emptyList(),
)

@HiltViewModel(assistedFactory = LicenceViewModel.Factory::class)
class LicenceViewModel
    @AssistedInject
    constructor(
        repository: LicencesRepository,
        @Assisted identifier: String,
    ) : ViewModel() {
        val uiState: StateFlow<LicenceUiState> =
            flow {
                val component = repository.component(identifier)
                if (component != null) {
                    val paragraphs =
                        repository
                            .licenceText(
                                component.licence,
                            ).split(PARAGRAPH_BREAK)
                            .filter(String::isNotBlank)
                    emit(LicenceUiState(component.name, paragraphs))
                }
            }.stateIn(viewModelScope, SharingStarted.Eagerly, LicenceUiState())

        @AssistedFactory
        interface Factory {
            fun create(identifier: String): LicenceViewModel
        }

        private companion object {
            val PARAGRAPH_BREAK = Regex("""\r?\n\s*\r?\n""")
        }
    }
