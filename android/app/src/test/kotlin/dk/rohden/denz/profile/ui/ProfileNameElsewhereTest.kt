package dk.rohden.denz.profile.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.R
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.user.LocalUser
import dk.rohden.denz.data.user.LocalUserRepository
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.navigation.navigationItem
import dk.rohden.denz.testing.showApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Clock
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class ProfileNameElsewhereTest {
    @get:Rule
    val rule = createComposeRule()

    private val database =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DenzDatabase::class.java)
            .build()
    private val nextId = AtomicInteger()
    private val repository =
        LocalUserRepository(database, Clock.systemUTC(), IdGenerator { "user-${nextId.incrementAndGet()}" })

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun aNameSetThroughTheRepositoryWhileProfileIsOffScreenShowsWhenProfileIsSelectedAgain() {
        rule.showApp(profileUser = RepositoryUser(repository))
        rule.navigationItem(R.string.profile_title).performClick()
        rule.onNodeWithText("Add your name").assertIsDisplayed()
        rule.navigationItem(R.string.home_title).performClick()

        runBlocking(Dispatchers.IO) { repository.setDisplayName("Aron") }
        rule.navigationItem(R.string.profile_title).performClick()

        rule.waitUntil(
            timeoutMillis = WAIT_MILLIS,
        ) { rule.onAllNodesWithText("Aron").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Aron").assertIsDisplayed()
        rule.onNodeWithText("Add your name").assertDoesNotExist()
        rule.onNodeWithText("Reload").assertDoesNotExist()
    }

    private class RepositoryUser(
        private val repository: LocalUserRepository,
    ) : ProfileUser {
        override fun observe(): Flow<LocalUser?> = repository.observe()

        override suspend fun setDisplayName(displayName: String?) = repository.setDisplayName(displayName)
    }

    private companion object {
        const val WAIT_MILLIS = 5_000L
    }
}
