package dk.rohden.denz.settings.ui

import androidx.test.core.app.ApplicationProvider
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.settings.data.Licence
import dk.rohden.denz.settings.data.LicencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class LicenceViewModelTest {
    private val repository = LicencesRepository(ApplicationProvider.getApplicationContext(), Dispatchers.Unconfined)

    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun showsTheComponentNameAndEveryLineOfItsFullLicenceText() =
        runTest {
            val fullText = repository.licenceText(Licence.APACHE_2_0)

            LicenceViewModel(repository, "res/drawable/ic_*.xml").uiState.test {
                val state = expectMostRecentItem()

                assertThat(state.componentName).isEqualTo("Material Symbols")
                assertThat(state.paragraphs.joinToString("\n").nonBlankLines()).isEqualTo(fullText.nonBlankLines())
            }
        }

    @Test
    fun anUnknownComponentShowsNoLicenceText() =
        runTest {
            LicenceViewModel(repository, "com.example:unknown").uiState.test {
                assertThat(expectMostRecentItem()).isEqualTo(LicenceUiState())
            }
        }

    @Test
    fun theLicencesListShowsEveryIndexedComponent() =
        runTest {
            LicencesViewModel(repository).uiState.test {
                assertThat(expectMostRecentItem().components).isEqualTo(repository.components())
            }
        }

    private fun String.nonBlankLines(): List<String> = lines().filter(String::isNotBlank).map(String::trimEnd)
}
