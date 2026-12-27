package dk.rohden.denz.data.masterdata

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isGreaterThan
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import dk.rohden.denz.domain.exercise.TrackingType
import dk.rohden.denz.domain.exercise.WeightConvention.Known
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.starterBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

private const val GROUP = "serratus"
private const val TYPE = "safety_bar"
private const val VARIATION = "deficit"

@RunWith(RobolectricTestRunner::class)
class ItemLifecycleRepositoryTest {
    private val data = MasterDataFixture()
    private val groups = data.repository.items
    private val types = data.equipmentRepository.items
    private val variations = data.variationRepository.items

    @Before
    fun seed() {
        data.seed(starterBundle())
        data.repository.saveName(GROUP, "Serratus", 24)
        data.equipmentRepository.saveName(TYPE, "Safety squat bar", NewEquipment(defaultIncrementKg = 2.5))
        data.variationRepository.saveName(VARIATION, "Deficit")
        data.awaitWrites()
    }

    @After
    fun close() = data.close()

    private fun exercise(
        id: String,
        muscles: List<String> = emptyList(),
        variationIds: List<String> = emptyList(),
        options: List<NewOption> = emptyList(),
    ) {
        data.exerciseRepository.saveMovement(
            id,
            "Movement $id",
            NewExercise(muscleIds = muscles, variationIds = variationIds, options = options),
        )
        data.awaitWrites()
    }

    private fun option(
        id: String,
        convention: Known = Known.PER_HAND,
    ) = NewOption(id, TYPE, convention, 0)

    private fun delete(
        items: ArchivableItems,
        id: String,
    ) = runBlocking(Dispatchers.IO) { items.delete(id) }

    private fun library() = runBlocking(Dispatchers.IO) { data.exerciseRepository.observe().first() }

    private fun archived(
        items: ArchivableItems,
        id: String,
    ) {
        items.setArchived(id, true)
        data.awaitWrites()
    }

    @Test
    fun aGroupIsCountedOnceForEachExerciseInAnyRoleArchivedOnesIncludedAndDeletedOnesNot() {
        runBlocking {
            groups.observeUsage(GROUP).test {
                assertThat(awaitItem()).isEqualTo(0)
                exercise("a", muscles = listOf(GROUP))
                assertThat(awaitItem()).isEqualTo(1)
                exercise("b", muscles = listOf(MasterDataFixture.defaultId("chest"), GROUP))
                assertThat(awaitItem()).isEqualTo(2)
                exercise(
                    "c",
                    muscles = listOf(MasterDataFixture.defaultId("chest"), MasterDataFixture.defaultId("abs"), GROUP),
                )
                assertThat(awaitItem()).isEqualTo(3)
                exercise("d", muscles = listOf(GROUP))
                assertThat(awaitItem()).isEqualTo(4)
                exercise("e", muscles = listOf(GROUP))
                assertThat(awaitItem()).isEqualTo(5)
                data.exerciseRepository.setArchived("e", true)
                data.awaitWrites()
                expectNoEvents()
                data.deleteExercise("d")
                assertThat(awaitItem()).isEqualTo(4)
            }
        }
    }

    @Test
    fun aTypeIsCountedOnceForAnExerciseWithTwoOfItsOptions() {
        exercise("a", options = listOf(option("a1"), option("a2", Known.SINGLE)))
        exercise("b", options = listOf(option("b1")))
        exercise("c", options = listOf(option("c1")))
        exercise("d", options = listOf(option("d1")))

        runBlocking {
            types.observeUsage(TYPE).test {
                assertThat(awaitItem()).isEqualTo(4)
                data.optionRepository.remove("d1")
                assertThat(awaitItem()).isEqualTo(3)
                data.deleteExercise("c")
                assertThat(awaitItem()).isEqualTo(2)
            }
        }
    }

    @Test
    fun aVariationIsCountedAsFirstAndAsSecondOne() {
        val incline = MasterDataFixture.variationId("incline")
        exercise("a", variationIds = listOf(VARIATION))
        exercise("b", variationIds = listOf(VARIATION))
        exercise("c", variationIds = listOf(VARIATION))
        exercise("d", variationIds = listOf(incline, VARIATION))
        data.exerciseRepository.setArchived("c", true)
        data.awaitWrites()

        runBlocking {
            variations.observeUsage(VARIATION).test {
                assertThat(awaitItem()).isEqualTo(4)
                data.deleteExercise("a")
                assertThat(awaitItem()).isEqualTo(3)
            }
        }
    }

    @Test
    fun theUsedItemsAreThoseThatAnExerciseThatIsNotDeletedUses() {
        exercise("a", muscles = listOf(GROUP), variationIds = listOf(VARIATION), options = listOf(option("a1")))

        runBlocking(Dispatchers.IO) {
            assertThat(GROUP in groups.observeUsedIds().first()).isTrue()
            assertThat(TYPE in types.observeUsedIds().first()).isTrue()
            assertThat(VARIATION in variations.observeUsedIds().first()).isTrue()
        }
        data.deleteExercise("a")

        runBlocking(Dispatchers.IO) {
            assertThat(GROUP in groups.observeUsedIds().first()).isFalse()
            assertThat(TYPE in types.observeUsedIds().first()).isFalse()
            assertThat(VARIATION in variations.observeUsedIds().first()).isFalse()
        }
    }

    @Test
    fun aGroupThatCameIntoUseIsNotDeleted() {
        exercise("a", muscles = listOf(GROUP))
        val before = checkNotNull(data.row(GROUP))

        assertThat(delete(groups, GROUP)).isFalse()

        assertThat(data.row(GROUP)).isEqualTo(before)
    }

    @Test
    fun aTypeAndAVariationThatCameIntoUseAreNotDeleted() {
        exercise("a", variationIds = listOf(VARIATION), options = listOf(option("a1")))
        val type = checkNotNull(data.equipmentRow(TYPE))
        val variation = checkNotNull(data.variationRow(VARIATION))

        assertThat(delete(types, TYPE)).isFalse()
        assertThat(delete(variations, VARIATION)).isFalse()

        assertThat(data.equipmentRow(TYPE)).isEqualTo(type)
        assertThat(data.variationRow(VARIATION)).isEqualTo(variation)
    }

    @Test
    fun anUnusedGroupIsDeletedWithATombstoneThatWaitsForUploadAndUndoBringsItBack() {
        assertThat(delete(groups, GROUP)).isTrue()

        val deleted = checkNotNull(data.row(GROUP))
        assertThat(deleted.deletedAt).isNotNull()
        assertThat(deleted.localRevision).isGreaterThan(deleted.syncedRevision)

        groups.restore(GROUP)
        data.awaitWrites()

        val restored = checkNotNull(data.row(GROUP))
        assertThat(restored.deletedAt).isNull()
        assertThat(restored.name).isEqualTo("Serratus")
        assertThat(restored.recoverySeconds).isEqualTo(24 * 3600.0)
    }

    @Test
    fun anUnusedTypeAndVariationAreDeletedAndUndoBringsThemBackAsTheyWere() {
        assertThat(delete(types, TYPE)).isTrue()
        assertThat(delete(variations, VARIATION)).isTrue()
        assertThat(checkNotNull(data.equipmentRow(TYPE)).deletedAt).isNotNull()
        assertThat(checkNotNull(data.variationRow(VARIATION)).deletedAt).isNotNull()
        // The deletions wait to be uploaded.
        checkNotNull(data.equipmentRow(TYPE)).let { assertThat(it.localRevision).isGreaterThan(it.syncedRevision) }
        checkNotNull(data.variationRow(VARIATION)).let { assertThat(it.localRevision).isGreaterThan(it.syncedRevision) }

        types.restore(TYPE)
        variations.restore(VARIATION)
        data.awaitWrites()

        val type = checkNotNull(data.equipmentRow(TYPE))
        assertThat(type.deletedAt).isNull()
        assertThat(type.name).isEqualTo("Safety squat bar")
        assertThat(type.defaultConvention).isEqualTo(Known.TOTAL_INCL_BAR.code)
        assertThat(type.defaultIncrementKg).isEqualTo(2.5)
        val variation = checkNotNull(data.variationRow(VARIATION))
        assertThat(variation.deletedAt).isNull()
        assertThat(variation.name).isEqualTo("Deficit")
    }

    @Test
    fun aDeletedDefaultStaysDeletedAfterTheNextStart() {
        val neck = MasterDataFixture.defaultId("neck")
        assertThat(delete(groups, neck)).isTrue()

        data.seed(starterBundle())

        assertThat(checkNotNull(data.row(neck)).deletedAt).isNotNull()
    }

    @Test
    fun archivingKeepsTheItemsOnTheirExercisesAndCanBeUndone() {
        val incline = MasterDataFixture.variationId("incline")
        exercise("a", muscles = listOf(GROUP), variationIds = listOf(incline), options = listOf(option("a1")))

        archived(groups, GROUP)
        archived(types, TYPE)
        archived(variations, incline)

        assertThat(checkNotNull(data.row(GROUP)).archived).isTrue()
        assertThat(checkNotNull(data.equipmentRow(TYPE)).archived).isTrue()
        assertThat(checkNotNull(data.variationRow(incline)).archived).isTrue()
        val exercise = library().exercises.single { it.id == "a" }
        assertThat(exercise.muscles.map { it.name }).isEqualTo(listOf("Serratus"))
        assertThat(exercise.options.map { it.equipmentName }).isEqualTo(listOf("Safety squat bar"))
        assertThat(exercise.name.full).isEqualTo("Incline Movement a")

        groups.setArchived(GROUP, false)
        types.setArchived(TYPE, false)
        variations.setArchived(incline, false)
        data.awaitWrites()

        assertThat(checkNotNull(data.row(GROUP)).archived).isFalse()
        assertThat(checkNotNull(data.equipmentRow(TYPE)).archived).isFalse()
        assertThat(checkNotNull(data.variationRow(incline)).archived).isFalse()
    }

    @Test
    fun anArchivedGroupStillCountsForTheExercisesTaggedWithIt() {
        val neck = MasterDataFixture.defaultId("neck")
        data.exerciseRepository.saveMovement(
            "shrug",
            "Shrug",
            NewExercise(muscleIds = listOf(neck), trackingType = TrackingType.Known.REPS),
        )
        archived(groups, neck)

        val worked =
            runBlocking(Dispatchers.IO) { data.exerciseRepository.observeMusclesWorked("shrug").first() }

        assertThat(worked.map { it.name }).isEqualTo(listOf("Neck"))
    }
}
