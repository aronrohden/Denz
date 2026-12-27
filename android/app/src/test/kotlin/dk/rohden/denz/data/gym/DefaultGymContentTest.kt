package dk.rohden.denz.data.gym

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.LocalDataDetector
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.portable.data.DEFAULT_CONTENT_VERSION
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.defaultBundle
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val DEFAULT_GYM_ID = DefaultIds.of("gym", "gym.default")

/** The gym that every install starts with, through a first launch, updates and the user's own changes. */
@RunWith(RobolectricTestRunner::class)
class DefaultGymContentTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    private fun update() = data.seed(defaultBundle(version = DEFAULT_CONTENT_VERSION + 1))

    private fun sql(statement: String) =
        data.database.openHelper.writableDatabase
            .execSQL(statement)

    private fun rename(name: String) =
        sql("UPDATE gym SET name = '$name', local_revision = local_revision + 1 WHERE id = '$DEFAULT_GYM_ID'")

    private fun delete() =
        sql("UPDATE gym SET deleted_at = 1, local_revision = local_revision + 1 WHERE id = '$DEFAULT_GYM_ID'")

    private fun storedRows(): List<Pair<String, Boolean>> =
        data.database.openHelper.readableDatabase
            .query("SELECT name, deleted_at IS NOT NULL FROM gym ORDER BY name")
            .use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0) to (cursor.getInt(1) == 1)) }
            }

    private fun rowCount(table: String): Int =
        data.database.openHelper.readableDatabase
            .query("SELECT COUNT(*) FROM $table")
            .use { it.apply { moveToFirst() }.getInt(0) }

    private fun choose(gymId: String) {
        data.useWeightUnit(WeightUnit.KG)
        runBlocking(Dispatchers.IO) {
            val dao = data.database.userPreferencesDao()
            dao.update(checkNotNull(dao.findLive()).copy(defaultGymId = gymId))
        }
    }

    private fun hasLocalData() = runBlocking { LocalDataDetector(data.database, Dispatchers.IO).hasLocalData() }

    @Test
    fun theFirstLaunchAddsOneDefaultGymWithEverythingAvailable() {
        data.importer().start()
        data.awaitWrites()

        val gym = data.storedGyms().single()
        assertThat(gym.id).isEqualTo(DEFAULT_GYM_ID)
        assertThat(gym.name).isEqualTo("My gym")
        assertThat(gym.everythingAvailable).isTrue()
        assertThat(gym.platesUnlimited).isTrue()
        assertThat(gym.defaultKey).isEqualTo("gym.default")
        assertThat(
            listOf(
                gym.nameChangedAt,
                gym.everythingAvailableChangedAt,
                gym.platesUnlimitedChangedAt,
                gym.defaultKeyChangedAt,
            ).distinct(),
        ).containsExactly(Instant.EPOCH)
        assertThat(gym.createdAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(rowCount("gym_equipment")).isEqualTo(0)
        assertThat(rowCount("gym_plate")).isEqualTo(0)
        assertThat(data.gymOverviews().single().isDefault).isTrue()
    }

    @Test
    fun aRestartAndAnUpdateDoNotAddItAgain() {
        data.seed()
        val before = data.storedGyms()

        data.seed()
        update()

        assertThat(data.storedGyms()).isEqualTo(before)
        assertThat(rowCount("gym")).isEqualTo(1)
    }

    @Test
    fun anUpdateFromAVersionWithoutGymsAddsItAndLeavesTheRest() {
        data.seed(defaultBundle(version = 1) { copy(gyms = emptyList()) })
        data.addChestExercise("own", "Own press")
        val exercises = data.storedExercises()
        assertThat(data.storedGyms()).isEmpty()

        data.seed()

        assertThat(data.storedGyms().single().name).isEqualTo("My gym")
        assertThat(data.storedExercises()).isEqualTo(exercises)
    }

    @Test
    fun anEditedDefaultGymKeepsTheUsersName() {
        data.seed()
        rename("Central")

        data.seed()
        update()
        runBlocking { assertThat(data.defaultContent.restore()).isNotNull() }

        assertThat(storedRows()).containsExactly("Central" to false)
    }

    @Test
    fun aDeletedDefaultGymIsNeverBroughtBack() {
        data.seed()
        rename("Central")
        data.insert(gymRow("home", "Home"))
        choose("home")
        delete()

        data.seed()
        update()
        runBlocking { assertThat(data.defaultContent.restore()).isNotNull() }

        assertThat(storedRows()).containsExactly("Central" to true, "Home" to false)
        assertThat(data.gymOverviews().map { it.name to it.isDefault }).containsExactly("Home" to true)
        assertThat(data.preferencesRow()?.defaultGymId).isEqualTo("home")
    }

    @Test
    fun theUntouchedDefaultGymIsNotLocalData() {
        data.seed()

        assertThat(hasLocalData()).isFalse()
    }

    @Test
    fun anEditedDefaultGymIsLocalData() {
        data.seed()
        rename("Central")

        assertThat(hasLocalData()).isTrue()
    }

    @Test
    fun aDeletedDefaultGymIsLocalData() {
        data.seed()
        delete()

        assertThat(hasLocalData()).isTrue()
    }

    @Test
    fun aGymOfTheUsersOwnIsLocalData() {
        data.seed()
        data.insert(gymRow("home", "Home"))

        assertThat(hasLocalData()).isTrue()
        assertThat(data.preferencesRow()?.defaultGymId).isNull()
    }
}
