package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.R
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.domain.exercise.WeightConvention
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private data class Default(
    val name: String,
    val convention: String,
    val incrementKg: Double?,
    val showInName: Boolean = true,
)

private val DEFAULTS =
    listOf(
        Default("Barbell", "total_incl_bar", 2.5),
        Default("Dumbbell", "per_hand", 2.0),
        Default("Kettlebell", "single", 4.0),
        Default("Machine", "stack", 5.0),
        Default("Cable", "stack", 5.0),
        Default("Smith Machine", "total_incl_bar", 2.5),
        Default("EZ Bar", "total_incl_bar", 2.5),
        Default("Trap Bar", "total_incl_bar", 2.5),
        Default("Bodyweight", "bodyweight", 2.5, showInName = false),
        Default("Resistance Band", "assisted", null),
        Default("Treadmill", "bodyweight", null),
        Default("Exercise Bike", "bodyweight", null),
        Default("Rowing Machine", "bodyweight", null, showInName = false),
    )

@RunWith(RobolectricTestRunner::class)
class EquipmentStarterTest {
    private val data = MasterDataFixture()

    private fun names() = data.storedEquipment().map { it.name }

    // The next app version, whose starter set has one item more.
    private fun update() =
        StarterSet(
            version = 2,
            muscleGroups = StarterSet().muscleGroups,
            equipment =
                StarterSet().equipment +
                    StarterEquipment("new_item", R.string.equipment_add, WeightConvention.Known.STACK, null),
            variations = StarterSet().variations,
            exercises = StarterSet().exercises,
        )

    @After
    fun close() = data.close()

    @Test
    fun theFirstLaunchStoresTheThirteenDefaultTypesWithTheirValues() {
        data.seed()

        assertThat(
            data.storedEquipment().map {
                Default(it.name, it.defaultConvention, it.defaultIncrementKg, it.showInName)
            },
        ).containsExactlyInAnyOrder(*DEFAULTS.toTypedArray())
        assertThat(checkNotNull(data.equipmentNamed("Smith Machine")).defaultKey)
            .isEqualTo("equipment.smith_machine")
        assertThat(checkNotNull(data.equipmentNamed("Barbell")).id).isEqualTo(equipmentId("barbell"))
    }

    @Test
    fun aSeededTypeHasChangeTimeZeroAndIsNeverUploaded() {
        data.seed()

        data.storedEquipment().forEach {
            assertThat(
                listOf(
                    it.nameChangedAt,
                    it.defaultConventionChangedAt,
                    it.defaultIncrementKgChangedAt,
                    it.showInNameChangedAt,
                    it.archivedChangedAt,
                    it.defaultKeyChangedAt,
                ).toSet(),
            ).isEqualTo(setOf(Instant.EPOCH))
            assertThat(it.localRevision).isEqualTo(1L)
        }
        val type = checkNotNull(SyncRegistry().find("equipment"))
        val row = checkNotNull(SyncRowStore(data.database).find(type, equipmentId("barbell")))
        assertThat(row.isPristine(type)).isTrue()
    }

    @Test
    fun restartingAndUpdatingKeepEachDefaultExactlyOnce() {
        repeat(3) { data.seed() }
        assertThat(data.storedEquipment()).hasSize(13)

        data.seed(update())

        assertThat(data.storedEquipment()).hasSize(14)
        assertThat(names().toSet()).hasSize(14)
        assertThat(data.equipmentRow(equipmentId("new_item"))).isNotNull()
    }

    @Test
    fun aDeletedDefaultAndAnEditedOneStayAsTheUserLeftThem() {
        data.seed()
        data.update(
            checkNotNull(data.equipmentNamed("Rowing Machine")).copy(deletedAt = MasterDataFixture.NOW),
        )
        data.equipmentRepository.setDefaultIncrement(equipmentId("dumbbell"), 2.5)
        data.awaitWrites()

        data.seed()
        data.seed(update())

        assertThat(names()).doesNotContain("Rowing Machine")
        assertThat(checkNotNull(data.equipmentRow(equipmentId("rowing_machine"))).deletedAt)
            .isEqualTo(MasterDataFixture.NOW)
        assertThat(checkNotNull(data.equipmentRow(equipmentId("dumbbell"))).defaultIncrementKg).isEqualTo(2.5)
    }
}
