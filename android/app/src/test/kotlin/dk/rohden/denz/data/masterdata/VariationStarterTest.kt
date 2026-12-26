package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.variationId
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val VARIATIONS =
    listOf(
        "Close-Grip",
        "Decline",
        "Eccentric",
        "Incline",
        "Neutral-Grip",
        "Paused",
        "Reverse-Grip",
        "Seated",
        "Single-Arm",
        "Single-Leg",
        "Standing",
        "Wide-Grip",
    )

@RunWith(RobolectricTestRunner::class)
class VariationStarterTest {
    private val data = MasterDataFixture()

    private fun names() = data.storedVariations().map { it.name }

    // The next app version, whose starter set has one item more.
    private fun update() =
        StarterSet(
            version = 2,
            muscleGroups = StarterSet().muscleGroups,
            equipment = StarterSet().equipment,
            variations = StarterSet().variations + StarterVariation("new_item", R.string.variation_add),
            exercises = StarterSet().exercises,
        )

    @After
    fun close() = data.close()

    @Test
    fun theFirstLaunchStoresTheTwelveDefaultVariations() {
        data.seed()

        assertThat(names()).containsExactlyInAnyOrder(*VARIATIONS.toTypedArray())
        assertThat(checkNotNull(data.variationNamed("Close-Grip")).defaultKey).isEqualTo("variation.close_grip")
        assertThat(checkNotNull(data.variationNamed("Incline")).id).isEqualTo(variationId("incline"))
    }

    @Test
    fun aSeededVariationHasChangeTimeZeroAndIsNeverUploaded() {
        data.seed()

        data.storedVariations().forEach {
            assertThat(listOf(it.nameChangedAt, it.archivedChangedAt, it.defaultKeyChangedAt).toSet())
                .isEqualTo(setOf(Instant.EPOCH))
            assertThat(it.localRevision).isEqualTo(1L)
        }
        val type = checkNotNull(SyncRegistry().find("variation"))
        val row = checkNotNull(SyncRowStore(data.database).find(type, variationId("incline")))
        assertThat(row.isPristine(type)).isTrue()
    }

    @Test
    fun restartingAndUpdatingKeepEachDefaultExactlyOnce() {
        repeat(3) { data.seed() }
        assertThat(data.storedVariations()).hasSize(12)

        data.seed(update())

        assertThat(data.storedVariations()).hasSize(13)
        assertThat(names().toSet()).hasSize(13)
    }

    @Test
    fun aDeletedDefaultAndARenamedOneStayAsTheUserLeftThem() {
        data.seed()
        data.update(checkNotNull(data.variationNamed("Paused")).copy(deletedAt = MasterDataFixture.NOW))
        data.variationRepository.saveName(variationId("eccentric"), "Negative")
        data.awaitWrites()

        data.seed()
        data.seed(update())

        assertThat(names()).doesNotContain("Paused")
        assertThat(names()).doesNotContain("Eccentric")
        assertThat(checkNotNull(data.variationRow(variationId("eccentric"))).name).isEqualTo("Negative")
        assertThat(checkNotNull(data.variationRow(variationId("paused"))).deletedAt).isEqualTo(MasterDataFixture.NOW)
    }
}
