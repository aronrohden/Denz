package dk.rohden.denz.profile.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.FakeProfileUser
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flow
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class NameEditorTest {
    @get:Rule
    val rule = createComposeRule()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun tappingTheHeaderOpensTheEditorShowingTheCurrentNameAndCounter() {
        val user = FakeProfileUser("Aron")
        showProfile(user)

        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.onNodeWithText("Edit name").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("Aron")
        rule.onNodeWithText("4 / 40").assertIsDisplayed()
    }

    @Test
    fun theEditorOpensEmptyForAUserWithoutAName() {
        showProfile(FakeProfileUser(null))

        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        assertThat(fieldText()).isEqualTo("")
        rule.onNodeWithText("0 / 40").assertIsDisplayed()
    }

    @Test
    fun tappingBeforeTheFirstObservationOpensWithTheStoredNameWhenItArrives() {
        val user = FakeProfileUser("Stored name")
        val releaseInitialName = CompletableDeferred<Unit>()
        val delayedUser =
            object : ProfileUser by user {
                override fun observe() =
                    flow {
                        releaseInitialName.await()
                        user.observe().collect { emit(it) }
                    }
            }
        showProfile(delayedUser)

        rule.onNodeWithText("Add your name").assertIsDisplayed()
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().assertDoesNotExist()

        releaseInitialName.complete(Unit)

        rule.onNodeWithText("Edit name").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("Stored name")
        rule.field().performTextReplacement("Typed name ")
        user.changeElsewhere("A name from storage")
        assertThat(fieldText()).isEqualTo("Typed name ")
    }

    @Test
    fun everyTypedValueIsWrittenAtOnceWithoutASaveButton() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.field().performTextReplacement("Aron ")
        rule.field().performTextReplacement("Aron R")

        assertThat(user.writes).containsExactly("Aron", "Aron R")
        rule.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun backClosesTheEditorAndTheHeaderShowsTheEditedName() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron R")

        Espresso.pressBack()
        rule.waitForIdle()

        rule.onNodeWithText("Edit name").assertDoesNotExist()
        rule.onNodeWithText("Aron R").assertIsDisplayed()
        assertThat(user.writes.last()).isEqualTo("Aron R")
    }

    @Test
    fun theKeyboardDoneActionClosesTheEditorKeepingTheEditedName() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron R")

        rule.field().performImeAction()
        rule.waitForIdle()

        rule.onNodeWithText("Edit name").assertDoesNotExist()
        rule.onNodeWithText("Aron R").assertIsDisplayed()
        assertThat(user.writes.last()).isEqualTo("Aron R")
    }

    @Test
    fun anOutsideTapClosesTheEditorKeepingTheEditedName() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron R")

        rule.onNode(hasClickAction() and hasContentDescription("Close sheet")).performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Edit name").assertDoesNotExist()
        rule.onNodeWithText("Aron R").assertIsDisplayed()
        assertThat(user.writes.last()).isEqualTo("Aron R")
    }

    @Test
    fun clearingTheTextClearsTheNameAndTheHeaderAsksForOne() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.field().performTextReplacement("   ")
        Espresso.pressBack()
        rule.waitForIdle()

        assertThat(user.writes.last()).isEqualTo(null)
        rule.onNodeWithText("Add your name").assertIsDisplayed()
    }

    @Test
    fun theFortyFirstCodePointIsRefusedInlineAndTheStoredNameIsNotReplaced() {
        val fortyEmoji = "💪".repeat(40)
        val user = FakeProfileUser(fortyEmoji)
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.onNodeWithText("40 / 40").assertIsDisplayed()

        rule.field().performTextReplacement(fortyEmoji + "💪")

        rule.onNodeWithText("Name can have at most 40 characters").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo(fortyEmoji)
        assertThat(user.writes).isEmpty()
        Espresso.pressBack()
        rule.waitForIdle()
        rule.onNodeWithText(fortyEmoji).assertIsDisplayed()
    }

    @Test
    fun aLargePaddedPasteStoresAndRestoresOnlyTheTrimmedName() {
        val name = "💪".repeat(40)
        val user = FakeProfileUser(null)
        val viewModel = ProfileViewModel(user, FakeProfileAccount(), applicationScope = scope, observationScope = scope)
        val restoration = StateRestorationTester(rule)
        restoration.setContent(profileUnderTest(viewModel))
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.field().performTextReplacement(" ".repeat(1_000_000) + name)

        assertThat(user.writes).containsExactly(name)
        assertThat(fieldText().length).isEqualTo(name.length)
        restoration.emulateSavedInstanceStateRestore()
        assertThat(fieldText()).isEqualTo(name)
        rule.onNodeWithText("40 / 40").assertIsDisplayed()
    }

    @Test
    fun aLineBreakIsRefusedInlineAndTheStoredNameIsNotReplaced() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.field().performTextReplacement("Aron\nRohden")

        rule.onNodeWithText("Name cannot contain line breaks").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("Aron")
        assertThat(user.writes).isEmpty()
        Espresso.pressBack()
        rule.waitForIdle()
        rule.onNodeWithText("Aron").assertIsDisplayed()
    }

    @Test
    fun aControlCharacterIsRefusedInlineAndTheStoredNameIsNotReplaced() {
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()

        rule.field().performTextReplacement("Aron\u0007")

        rule.onNodeWithText("Name cannot contain control characters").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("Aron")
        assertThat(user.writes).isEmpty()
    }

    @Test
    fun theInlineMessageGoesAwayWhenTheNextInputIsAccepted() {
        showProfile(FakeProfileUser("Aron"))
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron\u0007")
        rule.onNodeWithText("Name cannot contain control characters").assertIsDisplayed()

        rule.field().performTextReplacement("Aron R")

        rule.onNodeWithText("Name cannot contain control characters").assertDoesNotExist()
    }

    @Test
    fun editingOfflineAndSignedOutKeepsAndShowsTheNameExactlyAsWithNetwork() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        val user = FakeProfileUser("Aron")
        showProfile(user)
        rule.onNodeWithText("Local only").assertIsDisplayed()

        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron R")
        Espresso.pressBack()
        rule.waitForIdle()

        assertThat(user.writes.last()).isEqualTo("Aron R")
        rule.onNodeWithText("Aron R").assertIsDisplayed()
    }

    @Test
    fun theOpenEditorAndItsTypedTextSurviveARotation() {
        val user = FakeProfileUser("Aron")
        val viewModel = ProfileViewModel(user, FakeProfileAccount(), applicationScope = scope, observationScope = scope)
        val restoration = StateRestorationTester(rule)
        restoration.setContent(profileUnderTest(viewModel))
        rule.onNodeWithTag(PROFILE_HEADER_TAG).performClick()
        rule.field().performTextReplacement("Aron Rohd")

        restoration.emulateSavedInstanceStateRestore()

        rule.onNodeWithText("Edit name").assertIsDisplayed()
        assertThat(fieldText()).isEqualTo("Aron Rohd")
        assertThat(user.writes.last()).isNotEqualTo("Aron")
    }

    private fun showProfile(user: ProfileUser) {
        val viewModel = ProfileViewModel(user, FakeProfileAccount(), applicationScope = scope, observationScope = scope)
        rule.setContent(profileUnderTest(viewModel))
    }

    private fun profileUnderTest(viewModel: ProfileViewModel): @Composable () -> Unit =
        { DenzTheme { ProfileRoute(viewModel = viewModel, onOpenSettings = {}) } }

    private fun fieldText(): String =
        rule
            .field()
            .fetchSemanticsNode()
            .config[SemanticsProperties.EditableText]
            .text

    private fun androidx.compose.ui.test.junit4.ComposeTestRule.field() = onNode(hasSetTextAction())
}
