package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.masterdata.StarterSet
import dk.rohden.denz.data.masterdata.StarterSetSeeder
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.screenTitle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowConnectivityManager
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeScreenTest {
    private val scope = newTestScope()
    private val viewModel = newHomeViewModel(scope = scope)

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun removingASampleRowMakesItDisappearAndShowsAnUndoSnackbar() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }
        rule.onNodeWithText("Sample row 3").assertIsDisplayed()

        rule.onNodeWithContentDescription("Remove sample row 3").performClick()

        rule.onNodeWithText("Sample row 3").assertDoesNotExist()
        rule.onNodeWithText("Removed sample row 3").assertIsDisplayed()
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    @Test
    fun homeShowsItsTitleAndSampleRowsThatScrollToTheLastOne() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        rule.onNode(hasScrollAction()).performScrollToIndex(HomeUiState().rows.size)

        rule.onNodeWithText("Sample row ${HomeUiState().rows.size}").assertIsDisplayed()
    }

    @Test
    fun theListSpansTheFullWidthSoDraggingBesideTheTextStillScrolls() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }

        val list = rule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot

        assertThat(list.width).isEqualTo(root.width)
    }

    @Test
    fun tappingUndoBringsTheRemovedRowBackInItsExactPosition() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }
        val originalTop =
            rule
                .onNodeWithText("Sample row 3")
                .fetchSemanticsNode()
                .boundsInRoot.top
        rule.onNodeWithContentDescription("Remove sample row 3").performClick()
        rule.onNodeWithText("Sample row 3").assertDoesNotExist()

        rule.onNodeWithText("Undo").performClick()
        rule.waitForIdle()

        assertThat(
            rule
                .onNodeWithText("Sample row 3")
                .fetchSemanticsNode()
                .boundsInRoot.top,
        ).isEqualTo(originalTop)
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
    }

    @Test
    fun tappingAPersonalRecordPillOnARowOpensARichTooltipWithItsReasonAndAction() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }

        rule.onNodeWithContentDescription("Personal record, sample row 1").performClick()

        rule.onNodeWithText("A sample personal record").assertIsDisplayed()
        rule.onNodeWithText("View record").assertIsDisplayed()
    }

    @Test
    fun tappingAMissedPillOnARowOpensASheetWithAllItsActions() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }

        rule.onNodeWithContentDescription("Missed, sample row 3").performClick()

        rule.onNodeWithText("This sample session was missed").assertIsDisplayed()
        listOf("Reschedule", "Skip", "Swap day").forEach { rule.onNodeWithText(it).assertIsDisplayed() }
    }

    @Test
    fun thePinnedPrimaryActionStaysVisibleAtTheEndOfTheRowsAndRestoresRemovedRows() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }
        rule.onNodeWithContentDescription("Remove sample row 3").performClick()
        rule.onNode(hasScrollAction()).performScrollToIndex(HomeUiState().rows.size - 1)

        rule.onNodeWithText("Restore sample rows").assertIsDisplayed().performClick()

        rule.onNode(hasScrollAction()).performScrollToNode(hasText("Sample row 3"))
        rule.onNodeWithText("Sample row 3").assertIsDisplayed()
        rule.onNodeWithText("Removed sample row 3").assertDoesNotExist()
    }

    @Test
    fun theTopBarShowsSearchAndSortAndTheOverflowMenuRemovesTheFirstSampleRowWithUndo() {
        rule.setContent { DenzTheme { HomeRoute(viewModel) } }
        rule.onNodeWithContentDescription("Search").assertIsDisplayed()
        rule.onNodeWithContentDescription("Sort").assertIsDisplayed()

        rule.onNodeWithContentDescription("More options").performClick()
        rule.onNodeWithText("Remove first sample row").performClick()

        rule.onNodeWithText("Sample row 1").assertDoesNotExist()
        rule.onNodeWithText("Removed sample row 1").assertIsDisplayed()
    }

    @Test
    fun firstLaunchShowsUsableHomeBeforeLocalUserCreationCompletes() {
        val firstLaunch = FirstLaunchFixture(folder.newFolder())
        try {
            assertThat(firstLaunch.localUserRepository.observe().firstBlocking()).isEqualTo(null)
            firstLaunch.beginInitialization()

            showHomeRoute(firstLaunch.viewModel)
            assertHomeIsUsable()
            rule.onNodeWithText("Sign in").assertDoesNotExist()
            assertThat(firstLaunch.createdUser.isCompleted).isFalse()

            firstLaunch.finishInitialization()

            assertThat(firstLaunch.liveUserCount()).isEqualTo(1)
        } finally {
            firstLaunch.close()
        }
    }

    @Test
    fun firstLaunchOfflineAndSignedOutShowsUsableHomeAndCreatesLocalUser() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val connectivity = shadowOf(connectivityManager)
        val previousAirplaneMode =
            Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0)
        val firstLaunch = FirstLaunchFixture(folder.newFolder())

        try {
            Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
            connectivity.setActiveNetworkInfo(null)

            assertThat(
                Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0),
            ).isEqualTo(1)
            assertThat(connectivityManager.activeNetwork).isEqualTo(null)
            assertThat(firstLaunch.localUserRepository.observe().firstBlocking()).isEqualTo(null)
            firstLaunch.beginInitialization()

            showHomeRoute(firstLaunch.viewModel)
            assertHomeIsUsable()
            rule.onNodeWithText("Sign in").assertDoesNotExist()
            assertThat(firstLaunch.createdUser.isCompleted).isFalse()

            firstLaunch.finishInitialization()

            assertThat(firstLaunch.liveUserCount()).isEqualTo(1)
        } finally {
            firstLaunch.close()
            Settings.Global.putInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, previousAirplaneMode)
            ShadowConnectivityManager.reset()
        }
    }

    private fun showHomeRoute(firstLaunchViewModel: HomeViewModel) {
        rule.setContent {
            DenzTheme {
                DenzApp(homeViewModelProvider = { firstLaunchViewModel })
            }
        }
        rule.screenTitle(R.string.home_title).assertIsDisplayed()
    }

    private fun assertHomeIsUsable() {
        rule.onNodeWithText("Sample row 3").assertIsDisplayed()
        rule.onNodeWithContentDescription("Remove sample row 3").performClick()
        rule.onNodeWithText("Sample row 3").assertDoesNotExist()
        rule.onNodeWithText("Undo").assertIsDisplayed()
    }

    private companion object {
        const val INITIALIZATION_TIMEOUT_MILLIS = 5_000L
        val CREATED_AT: Instant = Instant.parse("2026-12-15T08:00:00Z")
    }

    private class FirstLaunchFixture(
        folder: File,
    ) {
        val database =
            Room
                .inMemoryDatabaseBuilder(
                    ApplicationProvider.getApplicationContext(),
                    DenzDatabase::class.java,
                ).build()
        private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val releaseTransaction = CompletableDeferred<Unit>()
        private val transactionStarted = CompletableDeferred<Unit>()
        private val ids = AtomicInteger()
        private val clock = Clock.fixed(CREATED_AT, ZoneOffset.UTC)
        val localUserRepository =
            LocalUserRepository(
                database = database,
                clock = clock,
                idGenerator = IdGenerator { "local-user-test-${ids.incrementAndGet()}" },
            )
        private val preferences = UserPreferencesRepository(database, localUserRepository, clock)
        private val dataStore =
            PreferenceDataStoreFactory.create(scope = applicationScope) { File(folder, "device.preferences_pb") }
        private val device = DevicePreferencesRepository(dataStore)
        val viewModel by lazy {
            newHomeViewModel(RepositoryHomeStores(localUserRepository, preferences, device), applicationScope)
        }
        lateinit var createdUser: kotlinx.coroutines.Deferred<LocalUser>
            private set

        fun beginInitialization() {
            applicationScope.launch {
                database.withTransaction {
                    transactionStarted.complete(Unit)
                    releaseTransaction.await()
                }
            }
            runBlocking {
                withTimeout(INITIALIZATION_TIMEOUT_MILLIS) {
                    transactionStarted.await()
                }
            }
            createdUser = applicationScope.async { localUserRepository.observe().first { it != null }!! }
            val queue = LocalUserWriteQueue(applicationScope)
            val context = ApplicationProvider.getApplicationContext<Context>()
            val seeder = StarterSetSeeder(context, StarterSet(), database, dataStore, queue, clock)
            val wiper = LocalDataWiper(queue, database, dataStore, localUserRepository, seeder, Dispatchers.IO)
            LocalUserInitializer(queue, wiper, localUserRepository) {}.initialize()
        }

        fun finishInitialization() {
            releaseTransaction.complete(Unit)
            runBlocking {
                withTimeout(INITIALIZATION_TIMEOUT_MILLIS) {
                    createdUser.await()
                }
            }
        }

        fun liveUserCount(): Int =
            runBlocking(Dispatchers.IO) {
                database.openHelper.readableDatabase
                    .query("SELECT COUNT(*) FROM user_profile WHERE deleted_at IS NULL")
                    .use { cursor ->
                        check(cursor.moveToFirst())
                        cursor.getInt(0)
                    }
            }

        fun close() {
            releaseTransaction.complete(Unit)
            runBlocking { applicationScope.coroutineContext[Job]?.cancelAndJoin() }
            database.close()
        }
    }
}

private fun Flow<LocalUser?>.firstBlocking(): LocalUser? =
    runBlocking(Dispatchers.IO) {
        first()
    }
