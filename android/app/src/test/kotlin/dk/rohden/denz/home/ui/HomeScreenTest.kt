package dk.rohden.denz.home.ui

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.rememberScrollableState
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.device.DevicePreferencesRepository
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.data.user.LocalUserWriteQueue
import dk.rohden.denz.data.user.UserPreferencesRepository
import dk.rohden.denz.data.workout.PendingReview
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.designsystem.theme.DenzTheme
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.navigation.DenzApp
import dk.rohden.denz.testing.FakeHomeWorkouts
import dk.rohden.denz.testing.NoWelcomeActions
import dk.rohden.denz.testing.NoWorkoutActions
import dk.rohden.denz.testing.PROGRESS_STAND_IN
import dk.rohden.denz.testing.TALL_CONTENT_ROWS
import dk.rohden.denz.testing.TestHomeRoute
import dk.rohden.denz.testing.defaultContentImporter
import dk.rohden.denz.testing.firstUseProgressViewModel
import dk.rohden.denz.testing.inReadingOrder
import dk.rohden.denz.testing.newHomeViewModel
import dk.rohden.denz.testing.newTestScope
import dk.rohden.denz.testing.screenTitle
import dk.rohden.denz.testing.scrollCurrentViewToEnd
import dk.rohden.denz.testing.string
import dk.rohden.denz.testing.tallWorkoutContent
import dk.rohden.denz.testing.workoutRow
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
    private val workouts = FakeHomeWorkouts()
    private val viewModel = newHomeViewModel(scope = scope, workouts = workouts)

    @get:Rule
    val rule = createComposeRule()

    @get:Rule
    val folder = TemporaryFolder()

    @After
    fun cancelScope() {
        scope.cancel()
    }

    @Test
    fun tappingProgressInTheToggleShowsProgressAsSelected() {
        showHome()
        rule.toggle(CURRENT).assertIsSelected()
        rule.onNodeWithText(PLACEHOLDER).assertDoesNotExist()

        rule.toggle(PROGRESS).performClick()

        rule.onNodeWithText(PLACEHOLDER).assertIsDisplayed()
        rule.toggle(PROGRESS).assertIsSelected()
        rule.toggle(CURRENT).assertIsNotSelected()
    }

    @Test
    fun theToggleStaysAtTheTopWhileTheCurrentViewScrolls() {
        workouts.reviews.value = tallWorkoutContent()
        showHome()

        rule.scrollCurrentViewToEnd()

        rule.onNodeWithText(workoutRow(TALL_CONTENT_ROWS - 1)).assertIsDisplayed()

        rule.toggle(CURRENT).assertIsDisplayed()
        rule.toggle(PROGRESS).assertIsDisplayed()
    }

    @Test
    fun theToggleIsAChoiceOfTwoThatTellsWhichViewIsSelected() {
        showHome()

        rule.toggle(CURRENT).assertTextEquals(CURRENT).assertIsSelected()
        rule.toggle(PROGRESS).assertTextEquals(PROGRESS).assertIsNotSelected()
        listOf(CURRENT, PROGRESS).forEach {
            val node = rule.toggle(it).fetchSemanticsNode()
            assertThat(node.config[SemanticsProperties.Role]).isEqualTo(Role.RadioButton)
        }
        rule.onAllNodes(isSelectable() and hasParent(hasSelectableGroup())).assertCountEquals(2)
        val readingOrder =
            rule
                .onRoot()
                .fetchSemanticsNode()
                .inReadingOrder()
                .filter { SemanticsProperties.Selected in it.config }
                .map { node -> node.config[SemanticsProperties.Text].single().text }
        assertThat(readingOrder).containsExactly(CURRENT, PROGRESS)
    }

    @Test
    fun swipingFromRightToLeftOnCurrentShowsProgress() {
        showHome()

        rule.onRoot().performTouchInput { swipeLeft() }

        rule.onNodeWithText(PLACEHOLDER).assertIsDisplayed()
        rule.toggle(PROGRESS).assertIsSelected()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.PROGRESS)
    }

    @Test
    fun swipingFromLeftToRightOnProgressShowsCurrent() {
        workouts.reviews.value = listOf(PendingReview("review", WORKOUT, 1))
        showHome()
        rule.toggle(PROGRESS).performClick()
        rule.onNodeWithText(WORKOUT).assertDoesNotExist()

        rule.onRoot().performTouchInput { swipeRight() }

        rule.onNodeWithText(WORKOUT).assertIsDisplayed()
        rule.toggle(CURRENT).assertIsSelected()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
    }

    @Test
    fun aDragBackBeforeTheAnimationEndsLeavesTheToggleOnCurrent() {
        showHome()
        rule.mainClock.autoAdvance = false
        rule.toggle(PROGRESS).performClick()
        rule.mainClock.advanceTimeBy(SOME_FRAMES_MILLIS)

        rule.onRoot().performTouchInput { swipeRight() }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.toggle(CURRENT).assertIsSelected()
        rule.onNodeWithText(PLACEHOLDER).assertDoesNotExist()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
        rule.toggle(PROGRESS).performClick()
        rule.onNodeWithText(PLACEHOLDER).assertIsDisplayed()
    }

    @Test
    fun tappingCurrentBeforeTheAnimationToProgressEndsShowsCurrent() {
        showHome()
        rule.mainClock.autoAdvance = false
        rule.toggle(PROGRESS).performClick()
        rule.mainClock.advanceTimeBy(MOST_OF_THE_ANIMATION_MILLIS)

        rule.toggle(CURRENT).performClick()
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()

        rule.toggle(CURRENT).assertIsSelected()
        rule.onNodeWithText(PLACEHOLDER).assertDoesNotExist()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
    }

    @Test
    fun aDragOnContentThatScrollsSidewaysMovesTheContentAndStaysOnProgress() {
        var moved = 0f
        var selected by mutableStateOf(HomeView.PROGRESS)
        rule.setContent {
            DenzTheme {
                HomeScreen(
                    uiState = HomeUiState(selectedView = selected, workoutLive = false),
                    onSelectView = { selected = it },
                    onStartEmpty = {},
                    welcomeActions = NoWelcomeActions,
                    workoutActions = NoWorkoutActions,
                    progressContent = {
                        val chart =
                            rememberScrollableState { delta ->
                                moved += delta
                                delta
                            }
                        Box(Modifier.testTag(CHART).fillMaxSize().scrollable(chart, Orientation.Horizontal))
                    },
                )
            }
        }

        rule.onNodeWithTag(CHART).performTouchInput { swipeRight() }
        rule.waitForIdle()

        assertThat(moved).isGreaterThan(0f)
        assertThat(selected).isEqualTo(HomeView.PROGRESS)
        rule.toggle(PROGRESS).assertIsSelected()
        rule.onNodeWithTag(CHART).assertIsDisplayed()
    }

    @Test
    fun scrollingTheCardsUpAndDownStaysOnCurrent() {
        workouts.reviews.value = tallWorkoutContent()
        showHome()

        rule.onRoot().performTouchInput { swipeUp() }
        rule.onRoot().performTouchInput { swipeDown() }

        rule.toggle(CURRENT).assertIsSelected()
        rule.onNodeWithText(workoutRow(0)).assertIsDisplayed()
        assertThat(viewModel.uiState.value.selectedView).isEqualTo(HomeView.CURRENT)
    }

    @Test
    fun homeShowsItsTitleAndTheViewSpansTheFullWidth() {
        showHome()

        rule.screenTitle(R.string.home_title).assertIsDisplayed()
        val list = rule.onNode(hasScrollToIndexAction() and hasVerticalScroll()).fetchSemanticsNode().boundsInRoot
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertThat(list.width).isEqualTo(root.width)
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

    private fun showHome() {
        rule.setContent { DenzTheme { TestHomeRoute(viewModel) } }
    }

    private fun showHomeRoute(firstLaunchViewModel: HomeViewModel) {
        val progress = firstUseProgressViewModel()
        rule.setContent {
            DenzTheme {
                ProvideRegionalSettings {
                    DenzApp(
                        homeViewModelProvider = { firstLaunchViewModel },
                        progressViewModelProvider = { progress },
                    )
                }
            }
        }
        rule.screenTitle(R.string.home_title).assertIsDisplayed()
    }

    private fun assertHomeIsUsable() {
        rule.toggle(PROGRESS).performClick()
        rule.onNodeWithText(string(R.string.progress_first_use)).assertIsDisplayed()
    }

    private companion object {
        const val PLACEHOLDER = PROGRESS_STAND_IN
        const val CURRENT = "Current"
        const val PROGRESS = "Progress"
        const val WORKOUT = "Workout content"
        const val CHART = "chart"
        const val SOME_FRAMES_MILLIS = 48L
        const val MOST_OF_THE_ANIMATION_MILLIS = 160L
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
            val defaultContent = defaultContentImporter(context, database, dataStore, queue, clock)
            val wiper =
                LocalDataWiper(queue, database, dataStore, localUserRepository, defaultContent, Dispatchers.IO) {}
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

private fun ComposeTestRule.toggle(view: String) = onNode(isSelectable() and hasText(view))

private fun hasSelectableGroup() = SemanticsMatcher.keyIsDefined(SemanticsProperties.SelectableGroup)

private fun hasVerticalScroll() = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

private fun Flow<LocalUser?>.firstBlocking(): LocalUser? =
    runBlocking(Dispatchers.IO) {
        first()
    }
