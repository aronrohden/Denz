package dk.rohden.denz

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ActivityScenario
import assertk.assertThat
import assertk.assertions.isEqualTo
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalDataWiper
import dk.rohden.denz.data.user.LocalUserInitializer
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.testing.replacingTheFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

private const val MESSAGE = "Old data isn't fully removed yet. Keep Denz open to save new changes."

/** The real app with a pending removal that the database refuses. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w411dp-h891dp")
class DelayedRemovalMessageTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val rule = createEmptyComposeRule()

    @Inject
    lateinit var devicePreferences: DataStore<Preferences>

    @Inject
    lateinit var database: DenzDatabase

    @Inject
    lateinit var localUser: LocalUserRepository

    @Inject
    lateinit var initializer: dagger.Lazy<LocalUserInitializer>

    @Before
    fun refuseAPendingRemoval() {
        hiltRule.inject()
        runBlocking(Dispatchers.IO) {
            localUser.setDisplayName("Aron")
            database.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER refuse BEFORE DELETE ON user_profile BEGIN SELECT RAISE(ABORT, 'refused'); END",
            )
            replacingTheFile { devicePreferences.edit { it[LocalDataWiper.REMOVAL_PENDING_KEY] = true } }
        }
    }

    // The DataStore lives as long as the test process, and the removal must not outlive the test.
    @After
    fun finishTheRemoval() {
        runBlocking(Dispatchers.IO) {
            database.openHelper.writableDatabase.execSQL("DROP TRIGGER refuse")
            withTimeout(WAIT_MILLIS) {
                devicePreferences.data.first { it[LocalDataWiper.REMOVAL_PENDING_KEY] == null }
            }
            replacingTheFile { devicePreferences.edit { it.clear() } }
        }
    }

    @Test
    fun homeIsShownWithoutWaitingWithTheMessageOnceAndStaysUsable() {
        initializer.get().initialize()

        ActivityScenario.launch(MainActivity::class.java).use {
            awaitMessage()
            rule.onNodeWithText("Progress").performClick()
            rule.waitUntil(WAIT_MILLIS) {
                rule
                    .onAllNodes(
                        hasText("Your progress appears here", substring = true),
                    ).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            rule.onNodeWithText("Your progress appears here", substring = true).assertIsDisplayed()

            dismissMessage()
            rule.onNodeWithText("Profile").performClick()
            assertNoMessage()
            assertOldDataIsStillStored()
        }
    }

    @Test
    fun profileShowsTheMessageOnceAndStaysUsable() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Profile").performClick()
            initializer.get().initialize()

            awaitMessage()
            rule.onNodeWithText("Aron").assertIsDisplayed()
            rule.onNodeWithContentDescription("Settings").performClick()
            rule.onNodeWithText("General").assertIsDisplayed()
            rule.onNodeWithContentDescription("Navigate up").performClick()

            dismissMessage()
            rule.onNodeWithText("Home").performClick()
            assertNoMessage()
            assertOldDataIsStillStored()
        }
    }

    @Test
    fun settingsShowsTheMessageOnceAndStaysUsable() {
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.onNodeWithText("Profile").performClick()
            rule.onNodeWithContentDescription("Settings").performClick()
            initializer.get().initialize()

            awaitMessage()
            rule.onNodeWithText("General").assertIsDisplayed()
            rule.onNodeWithContentDescription("Navigate up").performClick()
            rule.onNodeWithText("Aron").assertIsDisplayed()

            dismissMessage()
            rule.onNodeWithContentDescription("Settings").performClick()
            assertNoMessage()
            assertOldDataIsStillStored()
        }
    }

    private fun awaitMessage() {
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(MESSAGE).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun dismissMessage() {
        rule.mainClock.advanceTimeBy(SNACKBAR_MILLIS)
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithText(MESSAGE).fetchSemanticsNodes().isEmpty() }
    }

    private fun assertNoMessage() {
        rule.waitForIdle()
        rule.onNodeWithText(MESSAGE).assertDoesNotExist()
    }

    private fun assertOldDataIsStillStored() {
        runBlocking(Dispatchers.IO) {
            assertThat(localUser.observe().first()?.displayName).isEqualTo("Aron")
        }
    }

    private companion object {
        const val WAIT_MILLIS = 20_000L
        const val SNACKBAR_MILLIS = 11_000L
    }
}
