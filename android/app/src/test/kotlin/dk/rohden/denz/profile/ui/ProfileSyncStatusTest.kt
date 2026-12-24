package dk.rohden.denz.profile.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.Lifecycle
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.designsystem.DenzIcons
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.sync.data.SyncError
import dk.rohden.denz.sync.data.SyncStatus
import dk.rohden.denz.sync.ui.SYNC_STATUS_TAG
import dk.rohden.denz.sync.ui.syncIconTag
import dk.rohden.denz.testing.FakeProfileAccount
import dk.rohden.denz.testing.FakeProfileSync
import dk.rohden.denz.testing.FakeProfileUser
import dk.rohden.denz.testing.tapOutsideOpenPopups
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Duration

private const val ERROR = "Sync error"
private const val SESSION_ENDED = "Your session ended. Sign in again to keep syncing."
private const val REFUSED = "2 changes could not be saved to the cloud."
private const val FAILING = "Sync has failed several times. Your changes are safe on this device."

/** The status line in Profile's header and the explanation behind an error. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProfileSyncStatusTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val account = FakeProfileAccount(AccountState.SignedIn("aron@example.com"))
    private val sync = FakeProfileSync()

    private val texts =
        listOf(
            SyncStatus.Synced(Duration.ofSeconds(59)) to "Synced just now",
            SyncStatus.Synced(Duration.ofSeconds(-30)) to "Synced just now",
            SyncStatus.Synced(Duration.ofMinutes(5)) to "Synced 5 min ago",
            SyncStatus.Synced(Duration.ofMinutes(125)) to "Synced 2 h ago",
            SyncStatus.Synced(Duration.ofHours(25)) to "Synced 1 day ago",
            SyncStatus.Synced(Duration.ofDays(3)) to "Synced 3 days ago",
            SyncStatus.Offline(3, Duration.ofMinutes(5)) to "Offline, 3 changes waiting",
            SyncStatus.Offline(1, null) to "Offline, 1 change waiting",
            SyncStatus.Offline(0, Duration.ofMinutes(5)) to "Offline, synced 5 min ago",
            SyncStatus.Syncing(120) to "Syncing, 120 changes left",
            SyncStatus.Syncing(1) to "Syncing, 1 change left",
            SyncStatus.NotSyncedYet to "Not synced yet",
            SyncStatus.Error(SyncError.RepeatedFailures) to ERROR,
        )

    @Before
    fun resetFontScale() {
        RuntimeEnvironment.setFontScale(1f)
    }

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun everyStatusShowsItsTextInTheHeader() {
        show()

        texts.forEach { (status, text) ->
            sync.status.value = status

            rule.onNodeWithTag(SYNC_STATUS_TAG).assertIsDisplayed()
            assertThat(announced(), name = text).containsExactly(text)
        }
    }

    @Test
    fun everyStatusHasAnIconBesideItsText() {
        show()

        listOf(
            SyncStatus.Synced(Duration.ZERO) to DenzIcons.SignedIn,
            SyncStatus.Offline(1, null) to DenzIcons.LocalOnly,
            SyncStatus.Syncing(1) to DenzIcons.AccountBusy,
            SyncStatus.NotSyncedYet to DenzIcons.AccountBusy,
            SyncStatus.Error(SyncError.SessionEnded) to DenzIcons.SignInAgain,
        ).forEach { (status, icon) ->
            sync.status.value = status

            rule.onNodeWithTag(syncIconTag(icon), useUnmergedTree = true).assertIsDisplayed()
        }
    }

    @Test
    fun theLargeUploadStatusLeavesTheScreenUsable() {
        sync.status.value = SyncStatus.Syncing(120)
        show()

        rule.onNodeWithText("Aron").performClick()

        rule.onNodeWithText("Name").assertIsDisplayed()
    }

    @Test
    fun withoutASyncStatusThereIsNoLine() {
        show()

        rule.onAllNodesWithTag(SYNC_STATUS_TAG).assertCountEquals(0)
    }

    @Test
    fun atTwoHundredPercentEveryStatusIsAnnouncedInFullAndNotClipped() {
        RuntimeEnvironment.setFontScale(2f)
        show()

        texts.forEach { (status, text) ->
            sync.status.value = status

            val node = rule.onNodeWithTag(SYNC_STATUS_TAG).assertIsDisplayed().fetchSemanticsNode()
            assertThat(announced(), name = text).containsExactly(text)
            val layouts = mutableListOf<TextLayoutResult>()
            rule
                .onNodeWithText(text, useUnmergedTree = true)
                .fetchSemanticsNode()
                .config[SemanticsActions.GetTextLayoutResult]
                .action
                ?.invoke(layouts)
            val layout = layouts.single()
            assertThat(layout.didOverflowHeight, name = text).isFalse()
            assertThat((0 until layout.lineCount).none(layout::isLineEllipsized), name = text).isEqualTo(true)
            assertThat(layout.getLineEnd(layout.lineCount - 1, visibleEnd = true), name = text).isEqualTo(text.length)
            assertThat(node.size.height >= layout.size.height, name = text).isEqualTo(true)
        }
    }

    @Test
    fun onlyAnErrorCanBeTapped() {
        sync.status.value = SyncStatus.Synced(Duration.ZERO)
        show()
        rule.onNodeWithTag(SYNC_STATUS_TAG).assertHasNoClickAction()

        sync.status.value = SyncStatus.Error(SyncError.SessionEnded)

        rule.onNodeWithTag(SYNC_STATUS_TAG).assertHasClickAction()
        assertThat(
            rule
                .onNodeWithTag(SYNC_STATUS_TAG)
                .fetchSemanticsNode()
                .config[SemanticsProperties.Role],
        ).isEqualTo(Role.Button)
    }

    @Test
    fun aSingleTemporaryFailureShowsNoErrorToTap() {
        sync.status.value = SyncStatus.Synced(Duration.ofMinutes(5))
        show()

        rule.onAllNodesWithText(ERROR).assertCountEquals(0)
    }

    @Test
    fun anEndedSessionExplainsItselfAndOffersSignInAgain() {
        sync.status.value = SyncStatus.Error(SyncError.SessionEnded)
        show()

        openDetails()
        rule.onNodeWithText(SESSION_ENDED).assertIsDisplayed()
        rule.onAllNodesWithText("Try again").assertCountEquals(0)
        rule.onNode(hasText("Sign in again") and hasClickAction()).performClick()
        rule.waitForIdle()

        assertThat(account.calls).containsExactly("signIn")
        assertThat(account.activities.single()).isEqualTo(rule.activity)
        rule.onAllNodesWithText(SESSION_ENDED).assertCountEquals(0)
    }

    @Test
    fun refusedChangesAreCountedAndOfferTryAgain() {
        sync.status.value = SyncStatus.Error(SyncError.Refused(2))
        show()

        openDetails()
        rule.onNodeWithText(REFUSED).assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        rule.waitForIdle()

        assertThat(sync.retries).isEqualTo(1)
        rule.onAllNodesWithText(REFUSED).assertCountEquals(0)
    }

    @Test
    fun repeatedFailuresExplainThemselvesAndOfferTryAgain() {
        sync.status.value = SyncStatus.Error(SyncError.RepeatedFailures)
        show()

        openDetails()
        rule.onNodeWithText(FAILING).assertIsDisplayed()
        rule.onNodeWithText("Try again").performClick()
        rule.waitForIdle()

        assertThat(sync.retries).isEqualTo(1)
        assertThat(account.calls).isEmpty()
    }

    @Test
    fun theExplanationCanBeDismissedWithoutDoingAnything() {
        sync.status.value = SyncStatus.Error(SyncError.RepeatedFailures)
        show()
        openDetails()
        rule.onNodeWithText(FAILING).assertIsDisplayed()

        rule.runOnUiThread { tapOutsideOpenPopups() }
        rule.waitForIdle()

        rule.onAllNodesWithText(FAILING).assertCountEquals(0)
        assertThat(sync.retries).isEqualTo(0)
    }

    @Test
    fun theStatusIsOnlyFollowedWhileProfileIsResumed() {
        show()
        rule.waitForIdle()
        assertThat(sync.status.subscriptionCount.value).isEqualTo(1)

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.waitForIdle()

        assertThat(sync.status.subscriptionCount.value).isEqualTo(0)
    }

    private fun openDetails() {
        rule.onNodeWithText(ERROR).performClick()
    }

    private fun announced(): List<String> =
        rule
            .onNodeWithTag(SYNC_STATUS_TAG)
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .map { it.text }

    private fun show() {
        val viewModel = ProfileViewModel(FakeProfileUser("Aron"), account, scope, scope, sync)
        rule.setContent { DenzTheme { ProfileRoute(viewModel = viewModel, onOpenSettings = {}) } }
    }
}
