package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.each
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val STARTER_NAMES =
    listOf(
        "Abs",
        "Abductors",
        "Adductors",
        "Biceps",
        "Calves",
        "Chest",
        "Forearms",
        "Front delts",
        "Glutes",
        "Hamstrings",
        "Lats",
        "Lower back",
        "Neck",
        "Obliques",
        "Quads",
        "Rear delts",
        "Side delts",
        "Traps",
        "Triceps",
        "Upper back",
    )

@RunWith(RobolectricTestRunner::class)
class StarterSetSeederTest {
    private val data = MasterDataFixture()

    private fun names() = data.stored().map { it.name }

    // The next app version, whose starter set has one item more.
    private fun update() =
        StarterSet(
            version = 2,
            muscleGroups = StarterSet().muscleGroups + StarterMuscleGroup("new_item", R.string.muscle_group_add),
            equipment = StarterSet().equipment,
            variations = StarterSet().variations,
            exercises = StarterSet().exercises,
        )

    @After
    fun close() = data.close()

    @Test
    fun theFirstLaunchStoresTheFineGrainedDefaultGroups() {
        data.seed()

        assertThat(names()).containsExactlyInAnyOrder(*STARTER_NAMES.toTypedArray())
        assertThat(data.stored().map { it.defaultKey }.toSet()).hasSize(20)
        assertThat(checkNotNull(data.storedNamed("Front delts")).defaultKey).isEqualTo("muscle.front_delts")
        assertThat(checkNotNull(data.storedNamed("Chest")).id).isEqualTo(defaultId("chest"))
    }

    @Test
    fun everyDefaultGroupStartsWithFortyEightHours() {
        data.seed()

        assertThat(data.stored().map { it.recoverySeconds }).each { it.isEqualTo(172_800.0) }
    }

    @Test
    fun aSeededGroupHasChangeTimeZeroAndIsNeverUploaded() {
        data.seed()

        data.stored().forEach {
            assertThat(it.nameChangedAt).isEqualTo(Instant.EPOCH)
            assertThat(it.recoverySecondsChangedAt).isEqualTo(Instant.EPOCH)
            assertThat(it.archivedChangedAt).isEqualTo(Instant.EPOCH)
            assertThat(it.defaultKeyChangedAt).isEqualTo(Instant.EPOCH)
            assertThat(it.createdAt).isEqualTo(MasterDataFixture.NOW)
            assertThat(it.localRevision).isEqualTo(1L)
        }
        val type = checkNotNull(SyncRegistry().find("muscle_group"))
        val row = checkNotNull(SyncRowStore(data.database).find(type, defaultId("abs")))
        assertThat(row.isPristine(type)).isTrue()
    }

    @Test
    fun restartingAddsNoSecondCopy() {
        repeat(3) { data.seed() }

        assertThat(data.stored()).hasSize(20)
        assertThat(names().toSet()).hasSize(20)
    }

    @Test
    fun startingInTheBackgroundSeedsInTurnWithTheOtherWrites() {
        data.seeder().start()
        data.awaitWrites()

        assertThat(data.stored()).hasSize(20)
    }

    @Test
    fun anUpdateAddsOnlyTheNewItem() {
        data.seed()
        data.seed(update())

        assertThat(data.stored()).hasSize(21)
        assertThat(data.row(defaultId("new_item"))).isNotNull()
    }

    @Test
    fun aDeletedDefaultStaysDeletedAfterARestartAndAnUpdate() {
        data.seed()
        data.delete("Neck")

        data.seed()
        data.seed(update())

        assertThat(names()).doesNotContain("Neck")
        assertThat(checkNotNull(data.row(defaultId("neck"))).deletedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(names()).contains("Abs")
    }

    @Test
    fun anEditedDefaultKeepsTheUsersValuesAfterARestartAndAnUpdate() {
        data.seed()
        data.repository.saveName(defaultId("quads"), "Quadriceps", 48)
        data.repository.setRecoveryHours(defaultId("quads"), 72)
        data.awaitWrites()

        data.seed()
        data.seed(update())

        val quads = checkNotNull(data.row(defaultId("quads")))
        assertThat(quads.name).isEqualTo("Quadriceps")
        assertThat(quads.recoverySeconds).isEqualTo(259_200.0)
        assertThat(names()).doesNotContain("Quads")
    }
}
