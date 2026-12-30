package dk.rohden.denz.account.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.R
import dk.rohden.denz.auth.data.AccountLinkStore
import dk.rohden.denz.auth.ui.ACCOUNT_PROGRESS_TAG
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.profile.ui.ProfileViewModel
import dk.rohden.denz.profile.ui.RepositoryProfileAccount
import dk.rohden.denz.testing.ACCOUNT_ID
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.FakeDeletionApi
import dk.rohden.denz.testing.FakeProfileUser
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.emptyCalendarViewModel
import dk.rohden.denz.testing.emptyExercisesViewModel
import dk.rohden.denz.testing.emptyGymsViewModel
import dk.rohden.denz.testing.emptyProgramsViewModel
import dk.rohden.denz.testing.rememberHomeViewModel
import dk.rohden.denz.testing.runDeletionWorker
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.signInToDelete
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val DELETE = "Delete account"

/** From Profile to the deletion screen and back, over the real account and deletion. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class AccountDeletionJourneyTest {
    @get:Rule(order = 0)
    val folder = TemporaryFolder()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val restoration = StateRestorationTester(rule)
    private lateinit var fixture: AccountFixture

    @Before
    fun open() {
        fixture = AccountFixture(folder.root)
        fixture.signInToDelete()
    }

    @After
    fun close() {
        scope.cancel()
        fixture.close()
    }

    @Test
    fun openingTheScreenDeletesNothingAndItOpensOffline() {
        fixture.online = false
        show()

        openDeletion()

        rule.screenTitle(R.string.account_delete).assertIsDisplayed()
        rule.onNodeWithText("Keep data on this device").assertIsSelected()
        rule.onNodeWithText("Account: aron@example.com").assertIsDisplayed()
        assertNothingDeleted()
    }

    @Test
    fun backAndUpReturnToProfileWithNothingDeleted() {
        show()

        openDeletion()
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()

        openDeletion()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        assertNothingDeleted()
    }

    @Test
    fun theAcknowledgementIsUncheckedWhenTheScreenOpensAgain() {
        show()
        openDeletion()
        acknowledgement().performClick()
        rule.onNodeWithContentDescription("Navigate up").performClick()
        rule.waitForIdle()

        openDeletion()

        acknowledgement().assertIsOff()
    }

    @Test
    fun theChoiceSurvivesRotation() {
        show()
        openDeletion()
        rule.onNodeWithText("Remove data from this device").performClick()

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText("Remove data from this device").assertIsSelected()
    }

    @Test
    fun onceStartedProfileShowsItAndTheOtherScreensStayUsable() {
        show()
        openDeletion()
        acknowledgement().performClick()

        rule.onNode(hasText(DELETE) and hasClickAction()).performClick()

        rule.waitUntil { rule.onAllNodesWithText("Deleting account").fetchSemanticsNodes().isNotEmpty() }
        rule.screenTitle(R.string.profile_title).assertIsDisplayed()
        rule.onNodeWithTag(ACCOUNT_PROGRESS_TAG).assertIsDisplayed()
        listOf(DELETE, "Sign out", "Sign in").forEach { rule.onAllNodesWithText(it).assertCountEquals(0) }

        listOf(R.string.home_title, R.string.plan_title).forEach { title ->
            destination(title).performClick()
            rule.screenTitle(title).assertIsDisplayed()
        }
        destination(R.string.profile_title).performClick()
        rule.onNodeWithText("Deleting account").assertIsDisplayed()
    }

    @Test
    fun aFinishedDeletionSaysSoAndProfileShowsLocalOnly() {
        show()
        openDeletion()
        acknowledgement().performClick()
        rule.onNode(hasText(DELETE) and hasClickAction()).performClick()
        rule.waitUntil { rule.onAllNodesWithText("Deleting account").fetchSemanticsNodes().isNotEmpty() }

        runBlocking { fixture.runDeletionWorker(FakeDeletionApi()) }

        rule.waitUntil { rule.onAllNodesWithText("Your account was deleted").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Your account was deleted").assertIsDisplayed()
        rule.onNodeWithText("Local only").assertIsDisplayed()
        rule.onAllNodesWithText("Deleting account").assertCountEquals(0)
    }

    private fun destination(title: Int) =
        rule.onNode(
            hasClickAction() and
                (
                    hasText(rule.activity.getString(title)) or
                        hasContentDescription(rule.activity.getString(title))
                ),
        )

    private fun openDeletion() {
        rule.onNode(hasText(DELETE) and hasClickAction()).performClick()
        rule.waitForIdle()
    }

    private fun acknowledgement() = rule.onNode(isToggleable())

    private fun assertNothingDeleted() {
        runBlocking {
            assertThat(fixture.stored()[AccountLinkStore.PENDING_DELETION_KEY]).isNull()
            assertThat(fixture.stored()[AccountLinkStore.ACCOUNT_ID_KEY]).isEqualTo(ACCOUNT_ID)
        }
    }

    private fun show() {
        val profile =
            ProfileViewModel(
                FakeProfileUser("Aron"),
                RepositoryProfileAccount(fixture.repository, fixture.deletion()),
                scope,
                scope,
            )
        restoration.setContent {
            val home = rememberHomeViewModel()
            DenzTheme {
                ProvideRegionalSettings {
                    DenzApp(
                        homeViewModelProvider = { home },
                        profileViewModelProvider = { profile },
                        exercisesViewModelProvider = { emptyExercisesViewModel() },
                        gymsViewModelProvider = { emptyGymsViewModel() },
                        programsViewModelProvider = { emptyProgramsViewModel() },
                        calendarViewModelProvider = { emptyCalendarViewModel() },
                        accountDeletionViewModelProvider = {
                            viewModel {
                                AccountDeletionViewModel(
                                    fixture.repository,
                                    fixture.deletion(),
                                    fixture.network,
                                    createSavedStateHandle(),
                                    scope,
                                )
                            }
                        },
                    )
                }
            }
        }
        destination(R.string.profile_title).performClick()
    }
}
