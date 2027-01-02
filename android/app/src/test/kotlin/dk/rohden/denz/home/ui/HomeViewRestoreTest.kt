package dk.rohden.denz.home.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import dk.rohden.denz.R
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.FakeHomeStores
import dk.rohden.denz.testing.emptyCalendarViewModel
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.firstUseProgressViewModel
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.rememberProfileViewModel
import dk.rohden.denz.testing.string
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeViewRestoreTest {
    private val scope = newTestScope()

    @get:Rule
    val rule = createComposeRule()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun goingToPlanAndBackKeepsProgress() {
        rule.setContent { App() }
        toggle(R.string.home_view_progress).performClick()

        rule.navigationItem(R.string.plan_title).performClick()
        rule.navigationItem(R.string.home_title).performClick()

        toggle(R.string.home_view_progress).assertIsSelected()
    }

    @Test
    fun recreatingTheProcessKeepsProgress() {
        val restoration = StateRestorationTester(rule)
        restoration.setContent {
            // Holds nothing after the restore, as in a new process.
            val owner =
                remember {
                    object : ViewModelStoreOwner {
                        override val viewModelStore = ViewModelStore()
                    }
                }
            CompositionLocalProvider(LocalViewModelStoreOwner provides owner) { App() }
        }
        toggle(R.string.home_view_progress).performClick()
        rule.waitForIdle()

        restoration.emulateSavedInstanceStateRestore()

        toggle(R.string.home_view_progress).assertIsSelected()
    }

    private fun toggle(label: Int) = rule.onNode(isSelectable() and hasText(string(label)))

    @Composable
    private fun App() {
        DenzTheme {
            ProvideRegionalSettings {
                DenzApp(
                    homeViewModelProvider = {
                        viewModel {
                            newHomeViewModel(
                                FakeHomeStores(welcomeHandled = true),
                                scope,
                                savedState = createSavedStateHandle(),
                            )
                        }
                    },
                    progressViewModelProvider = { remember { firstUseProgressViewModel() } },
                    profileViewModelProvider = { rememberProfileViewModel() },
                    exercisesViewModelProvider = { emptyExercisesViewModel() },
                    gymsViewModelProvider = { emptyGymsViewModel() },
                    programsViewModelProvider = { emptyProgramsViewModel() },
                    calendarViewModelProvider = { emptyCalendarViewModel() },
                )
            }
        }
    }
}
