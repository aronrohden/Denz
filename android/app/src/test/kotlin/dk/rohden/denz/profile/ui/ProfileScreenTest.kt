package dk.rohden.denz.profile.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.auth.ui.accountIconTag
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.FakeProfileUser
import dk.rohden.denz.testing.RecordedRequests
import dk.rohden.denz.testing.deletion
import dk.rohden.denz.testing.showApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProfileScreenTest {
    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var openedSettings = 0

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun aUserWithANameSeesTheNameAndTheInitialOfTheirFirstLetter() {
        val user = FakeProfileUser("Aron Rohden")
        showProfile(user)

        rule.onNodeWithText("Aron Rohden").assertIsDisplayed()
        rule
            .onNodeWithTag(PROFILE_AVATAR_TAG, useUnmergedTree = true)
            .assertIsDisplayed()
        rule.onNodeWithText("A", useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithText("Add your name").assertCountEquals(0)
    }

    @Test
    fun aUserWithoutANameSeesAGenericPersonAvatarAndAddYourName() {
        showProfile(FakeProfileUser(null))

        rule.onNodeWithText("Add your name").assertIsDisplayed()
        rule.onNodeWithTag(PROFILE_AVATAR_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aNameStartingWithAnEmojiShowsTheGenericAvatarAndTheFullName() {
        showProfile(FakeProfileUser("💪 Aron"))

        rule.onNodeWithText("💪 Aron").assertIsDisplayed()
        rule.onNodeWithTag(PROFILE_AVATAR_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
        rule.onAllNodesWithText("💪", useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun aNameStartingWithASymbolShowsTheGenericAvatar() {
        showProfile(FakeProfileUser("-Aron"))

        rule.onNodeWithTag(PROFILE_AVATAR_ICON_TAG, useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aFortyCodePointNameAtTwoHundredPercentWrapsWithoutOverlapAndStaysFullyAvailable() {
        RuntimeEnvironment.setFontScale(2f)
        val name = "Anne-Katrine Rosenkrantz-Mortensen-Lunde"
        showProfile(FakeProfileUser(name))

        val header = rule.onNodeWithTag(PROFILE_HEADER_TAG).assertIsDisplayed().fetchSemanticsNode()
        val accountTitle = rule.onNodeWithText("Account & sync").fetchSemanticsNode()

        assertThat(header.config[SemanticsProperties.Text].map { it.text }).containsExactly(name)
        assertThat(header.boundsInRoot.bottom <= accountTitle.boundsInRoot.top).isTrue()
    }

    @Test
    fun theHeaderIsOneEditableTalkBackElementThatReadsTheNameWithoutTheAvatar() {
        showProfile(FakeProfileUser("Aron Rohden"))

        val header = rule.onNodeWithTag(PROFILE_HEADER_TAG).fetchSemanticsNode()

        assertThat(header.config[SemanticsProperties.Text].map { it.text }).containsExactly("Aron Rohden")
        assertThat(header.config[SemanticsProperties.Role]).isEqualTo(Role.Button)
        assertThat(header.config[SemanticsActions.OnClick].label).isEqualTo("Edit name")
        rule.onAllNodesWithText("A").assertCountEquals(0)
    }

    @Test
    fun theHeaderWithoutANameReadsAddYourNameAndCanBeEdited() {
        showProfile(FakeProfileUser(null))

        val header = rule.onNodeWithTag(PROFILE_HEADER_TAG).fetchSemanticsNode()

        assertThat(header.config[SemanticsProperties.Text].map { it.text }).containsExactly("Add your name")
        assertThat(header.config[SemanticsActions.OnClick].label).isEqualTo("Edit name")
    }

    @Test
    fun signedOutAccountAndSyncShowsLocalOnlyWithAnIconAndTheStorageText() {
        showProfile(FakeProfileUser(null))

        rule.onNodeWithText("Account & sync").assertIsDisplayed()
        rule.onNodeWithTag(accountIconTag(DenzIcons.LocalOnly), useUnmergedTree = true).assertIsDisplayed()
        rule.onNodeWithText("Local only").assertIsDisplayed()
        rule.onNodeWithText("Your data is stored only on this device").assertIsDisplayed()
    }

    @Test
    fun signedOutOffersAnEnabledSignInWithoutALaterVersionText() {
        showProfile(FakeProfileUser(null))

        rule.onNodeWithText("Sign in").assertIsDisplayed().assertIsEnabled()
        rule.onAllNodesWithText("later version", substring = true).assertCountEquals(0)
    }

    @Test
    fun showingProfileSignedOutBuildsNoSignInOrApiClientAndSendsNoRequest() {
        val fixture = AccountFixture(temporaryFolder.root)
        try {
            RecordedRequests().use { requests ->
                val viewModel =
                    ProfileViewModel(
                        FakeProfileUser("Aron"),
                        RepositoryProfileAccount(fixture.repository, fixture.deletion()),
                        applicationScope = scope,
                        observationScope = scope,
                    )
                rule.setContent {
                    DenzTheme { ProfileRoute(viewModel = viewModel, onOpenSettings = {}) }
                }
                rule.waitUntil { rule.onAllNodesWithText("Sign in").fetchSemanticsNodes().isNotEmpty() }
                rule.waitForIdle()

                assertThat(fixture.authClientRequests.get()).isEqualTo(0)
                assertThat(fixture.meApiRequests.get()).isEqualTo(0)
                assertThat(requests.uris).isEmpty()
            }
        } finally {
            fixture.close()
        }
    }

    @Test
    fun talkBackAnnouncesSignInAsAnEnabledButton() {
        showProfile(FakeProfileUser(null))

        val signIn = rule.onNodeWithText("Sign in").fetchSemanticsNode()

        assertThat(signIn.config.contains(SemanticsProperties.Disabled)).isFalse()
        assertThat(signIn.config[SemanticsProperties.Role]).isEqualTo(Role.Button)
        assertThat(signIn.config[SemanticsProperties.Text].map { it.text }).containsExactly("Sign in")
    }

    @Test
    fun offlineAccountAndSyncShowsTheSameLocalOnlyState() {
        showProfile(FakeProfileUser(null))
        val withNetwork = accountSectionTexts()

        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(context.getSystemService(android.net.ConnectivityManager::class.java)).setActiveNetworkInfo(null)
        rule.runOnIdle { }

        assertThat(accountSectionTexts()).isEqualTo(withNetwork)
        rule.onNodeWithText("Local only").assertIsDisplayed()
        rule.onNodeWithText("Sign in").assertIsEnabled()
    }

    @Test
    fun theDataSectionShowsImportAndItsPlaceholderBelowAccountAndSyncWithoutOtherActions() {
        showProfile(FakeProfileUser(null))

        val accountTitle = rule.onNodeWithText("Account & sync").fetchSemanticsNode().boundsInRoot
        val dataTitle =
            rule
                .onNodeWithText("Data")
                .assertIsDisplayed()
                .fetchSemanticsNode()
                .boundsInRoot
        rule.onNodeWithText("Export and backup options will appear here").assertIsDisplayed().assertTextEquals(
            "Export and backup options will appear here",
        )
        val clickableBelowData =
            rule
                .onAllNodes(hasClickAction())
                .fetchSemanticsNodes()
                .filter { it.boundsInRoot.top >= dataTitle.top }

        assertThat(dataTitle.top > accountTitle.top).isTrue()
        assertThat(clickableBelowData.map { node -> node.config[SemanticsProperties.Text].joinToString { it.text } })
            .containsExactly("Import from file")
    }

    @Test
    fun theHeaderThenAccountAndSyncThenDataAppearInThatOrder() {
        showProfile(FakeProfileUser("Aron"))

        val header =
            rule
                .onNodeWithTag(PROFILE_HEADER_TAG)
                .fetchSemanticsNode()
                .boundsInRoot.top
        val account =
            rule
                .onNodeWithText("Account & sync")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val data =
            rule
                .onNodeWithText("Data")
                .fetchSemanticsNode()
                .boundsInRoot.top

        assertThat(header < account && account < data).isTrue()
        rule.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test
    fun profileOnATabletIsACappedCentredColumnNextToTheNavigationRail() {
        RuntimeEnvironment.setQualifiers("w1280dp-h800dp")
        rule.showApp()
        rule.navigationItem(R.string.profile_title).performClick()

        val content = rule.onNodeWithTag(PROFILE_CONTENT_TAG).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        val railRight =
            listOf(R.string.home_title, R.string.plan_title, R.string.profile_title)
                .maxOf {
                    rule
                        .navigationItem(it)
                        .fetchSemanticsNode()
                        .boundsInRoot.right
                }

        assertThat(content.width <= 600.dp.value * rule.density.density).isTrue()
        assertThat(content.left >= railRight).isTrue()
        assertThat(content.right <= root.right).isTrue()
        assertThat(abs((content.left + content.right - railRight - root.right) / 2f) < 1f).isTrue()
        rule.onNodeWithText("Account & sync").assertIsDisplayed()
    }

    private fun showProfile(user: FakeProfileUser) {
        val viewModel = ProfileViewModel(user, FakeProfileAccount(), applicationScope = scope, observationScope = scope)
        rule.setContent {
            DenzTheme {
                ProfileRoute(viewModel = viewModel, onOpenSettings = { openedSettings += 1 })
            }
        }
    }

    private fun accountSectionTexts(): List<String> =
        listOf("Account & sync", "Local only", "Your data is stored only on this device", "Sign in").map {
            rule.onNodeWithText(it).fetchSemanticsNode().config[SemanticsProperties.Text].joinToString { text ->
                text.text
            }
        }
}
