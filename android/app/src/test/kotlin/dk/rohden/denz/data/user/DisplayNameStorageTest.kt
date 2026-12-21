package dk.rohden.denz.data.user

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import assertk.assertions.isTrue
import dk.rohden.denz.data.db.DenzDatabase
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.IdGenerator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
class DisplayNameStorageTest {
    private val clock = SteppedClock(Instant.parse("2026-12-15T08:00:00Z"))

    @Test
    fun settingANameStoresItWithAFreshChangeTimeAndRevision() =
        withDatabase { database, repository ->
            repository.ensureLocalUser()
            val created = database.userProfileDao().findLive()!!
            clock.now = Instant.parse("2026-12-15T09:30:00Z")

            repository.setDisplayName("Aron")

            val stored = database.userProfileDao().findLive()!!
            assertThat(repository.observe().first()?.displayName).isEqualTo("Aron")
            assertThat(stored.displayNameChangedAt).isEqualTo(clock.now)
            assertThat(stored.updatedAt).isEqualTo(clock.now)
            assertThat(stored.createdAt).isEqualTo(created.createdAt)
            assertThat(stored.localRevision).isEqualTo(created.localRevision + 1)
            assertThat(stored.isDirty()).isTrue()
        }

    @Test
    fun writingTheSameNameAgainChangesNothing() =
        withDatabase { database, repository ->
            repository.setDisplayName("Aron")
            val stored = database.userProfileDao().findLive()!!
            clock.now = Instant.parse("2026-12-15T11:00:00Z")

            repository.setDisplayName("Aron")

            assertThat(database.userProfileDao().findLive()).isEqualTo(stored)
        }

    @Test
    fun clearingTheNameStoresNoNameAndCountsAsAChange() =
        withDatabase { database, repository ->
            repository.setDisplayName("Aron")
            val named = database.userProfileDao().findLive()!!
            clock.now = Instant.parse("2026-12-15T11:00:00Z")

            repository.setDisplayName(null)

            val cleared = database.userProfileDao().findLive()!!
            assertThat(repository.observe().first()?.displayName).isEqualTo(null)
            assertThat(cleared.displayNameChangedAt).isEqualTo(clock.now)
            assertThat(cleared.localRevision).isEqualTo(named.localRevision + 1)
        }

    @Test
    fun aClockSetBackStillMovesTheNameChangeTimeForward() =
        withDatabase { database, repository ->
            clock.now = Instant.parse("2026-12-15T10:00:00.000Z")
            repository.setDisplayName("Aron")
            val firstChange = database.userProfileDao().findLive()!!.displayNameChangedAt
            clock.now = Instant.parse("2026-12-15T09:00:00Z")

            repository.setDisplayName("Aron R")

            val secondChange = database.userProfileDao().findLive()!!.displayNameChangedAt
            assertThat(secondChange).isGreaterThan(firstChange)
        }

    @Test
    fun aNameChangeLeavesThePreferencesRowUntouched() =
        withDatabase { database, repository ->
            repository.ensureLocalUser()
            val preferences = database.userPreferencesDao().findLive()!!
            clock.now = Instant.parse("2026-12-15T11:00:00Z")

            repository.setDisplayName("Aron")

            assertThat(database.userPreferencesDao().findLive()).isEqualTo(preferences)
        }

    @Test
    fun fortyAstralEmojiAndNonLatinNamesComeBackUnchanged() =
        withDatabase { _, repository ->
            val fortyEmoji = "💪".repeat(40)

            repository.setDisplayName(fortyEmoji)
            assertThat(repository.observe().first()?.displayName).isEqualTo(fortyEmoji)

            repository.setDisplayName("Søren 💪")
            assertThat(repository.observe().first()?.displayName).isEqualTo("Søren 💪")
        }

    @Test
    fun aNameConfirmedStoredIsStillTheNameAfterTheDatabaseIsReopened() =
        withReopenedDatabase(
            seed = { newRepository(it).setDisplayName("Aron R") },
        ) { database, _ ->
            assertThat(newRepository(database).observe().first()?.displayName).isEqualTo("Aron R")
            assertThat(database.userProfileDao().findLive()!!.isDirty()).isTrue()
        }

    @Test
    fun invalidNamesFromDiskReadAsNoNameWithoutRewritingTheRow() {
        listOf("a".repeat(41), "Test\u0007Name", "   ").forEach { invalidName ->
            withReopenedDatabase(
                seed = { database ->
                    newRepository(database).ensureLocalUser()
                    val dao = database.userProfileDao()
                    val invalid = requireNotNull(dao.findLive()).copy(displayName = invalidName)
                    dao.update(invalid)
                    invalid
                },
            ) { database, invalid ->
                assertThat(newRepository(database).observe().first()).isEqualTo(LocalUser(invalid.id, null))
                assertThat(database.userProfileDao().findLive()).isEqualTo(invalid)
            }
        }
    }

    private fun <Seed> withReopenedDatabase(
        seed: suspend (DenzDatabase) -> Seed,
        block: suspend (DenzDatabase, Seed) -> Unit,
    ) = runBlocking(Dispatchers.IO) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(DATABASE_NAME)
        var database = Room.databaseBuilder(context, DenzDatabase::class.java, DATABASE_NAME).build()
        try {
            val seeded = seed(database)
            database.close()

            database = Room.databaseBuilder(context, DenzDatabase::class.java, DATABASE_NAME).build()

            block(database, seeded)
        } finally {
            database.close()
            context.deleteDatabase(DATABASE_NAME)
        }
    }

    private fun withDatabase(block: suspend (DenzDatabase, LocalUserRepository) -> Unit) =
        runBlocking(Dispatchers.IO) {
            val database =
                Room
                    .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), DenzDatabase::class.java)
                    .build()
            try {
                block(database, newRepository(database))
            } finally {
                database.close()
            }
        }

    private fun newRepository(database: DenzDatabase): LocalUserRepository {
        val nextId = AtomicInteger()
        return LocalUserRepository(database, clock, IdGenerator { "display-name-test-${nextId.incrementAndGet()}" })
    }

    private class SteppedClock(
        var now: Instant,
    ) : Clock() {
        override fun getZone() = ZoneOffset.UTC

        override fun withZone(zone: java.time.ZoneId?): Clock = this

        override fun instant(): Instant = now
    }

    private companion object {
        const val DATABASE_NAME = "display-name-storage-test.db"
    }
}
