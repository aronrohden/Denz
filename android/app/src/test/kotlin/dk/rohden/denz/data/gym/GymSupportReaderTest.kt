package dk.rohden.denz.data.gym

import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isGreaterThan
import dk.rohden.denz.data.masterdata.NewEquipment
import dk.rohden.denz.domain.gym.GymSupport
import dk.rohden.denz.domain.gym.Support
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.gymEquipmentRow
import dk.rohden.denz.testing.gymRow
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.CoroutineContext

private const val CENTRAL = "central"
private const val HOME = "home"

@RunWith(RobolectricTestRunner::class)
class GymSupportReaderTest {
    private val data = MasterDataFixture().apply { seed() }
    private val reader = GymSupportReader(data.database, data.preferences, Dispatchers.Default)
    private val barbell = equipmentId("barbell")
    private val dumbbell = equipmentId("dumbbell")
    private val cable = equipmentId("cable")

    // The default gym of the seeded content is "My gym", which has everything available.
    private val myGym = data.storedGyms().single()

    @Before
    fun addGyms() {
        data.insert(gymRow(CENTRAL, "Central"), gymRow(HOME, "Home", everythingAvailable = false))
        data.insert(gymEquipmentRow(HOME, dumbbell), gymEquipmentRow(HOME, cable, available = false))
    }

    @After
    fun close() = data.close()

    private fun support(vararg required: String) =
        runBlocking(Dispatchers.IO) { reader.observe(required.toSet()).first() }

    private fun List<GymSupport>.at(gymId: String) = single { it.gymId == gymId }.support

    @Test
    fun aGymThatMissesEquipmentNamesItByName() {
        assertThat(support(barbell, dumbbell, cable))
            .containsExactly(
                GymSupport(myGym.id, "My gym", Support.Supported),
                GymSupport(CENTRAL, "Central", Support.Supported),
                GymSupport(HOME, "Home", Support.Missing(listOf(barbell, cable))),
            )
    }

    @Test
    fun theResultFollowsTheInventory() {
        runBlocking {
            reader.observe(setOf(barbell)).test {
                assertThat(awaitItem().at(HOME)).isEqualTo(Support.Missing(listOf(barbell)))

                data.gymInventoryRepository.setAvailable(HOME, barbell, true)

                assertThat(awaitItem().at(HOME)).isEqualTo(Support.Supported)
            }
        }
    }

    @Test
    fun theResultFollowsTheGymsTheEquipmentAndTheDefaultChoice() {
        runBlocking {
            reader.observe(setOf(barbell)).test {
                assertThat(awaitItem().map { it.gymId }).containsExactly(myGym.id, CENTRAL, HOME)

                data.gymRepository.setDefault(HOME)
                assertThat(awaitItem().map { it.gymId }).containsExactly(HOME, CENTRAL, myGym.id)

                data.gymRepository.saveName(CENTRAL, "Attic")
                assertThat(awaitItem().map { it.name }).containsExactly("Home", "Attic", "My gym")

                val type = checkNotNull(data.equipmentRow(barbell))
                data.update(type.copy(deletedAt = MasterDataFixture.NOW))
                assertThat(awaitItem().at(HOME)).isEqualTo(Support.Supported)
            }
        }
    }

    @Test
    fun anArchivedTypeCounts() {
        data.update(checkNotNull(data.equipmentRow(barbell)).copy(archived = true))

        assertThat(support(barbell).at(HOME)).isEqualTo(Support.Missing(listOf(barbell)))
    }

    @Test
    fun aNewEquipmentTypeIsMissingOnlyFromConfiguredGyms() {
        data.equipmentRepository.saveName("safety-squat-bar", "Safety squat bar", NewEquipment())
        data.awaitWrites()

        val result = support("safety-squat-bar")

        assertThat(result.at(HOME)).isEqualTo(Support.Missing(listOf("safety-squat-bar")))
        assertThat(result.at(CENTRAL)).isEqualTo(Support.Supported)
    }

    @Test
    fun bodyweightIsSupportedAtAConfiguredGymWithoutARowForIt() {
        assertThat(support(equipmentId("bodyweight")).at(HOME)).isEqualTo(Support.Supported)
    }

    @Test
    fun withNoGymLeftTheResultIsSupported() {
        runBlocking(Dispatchers.IO) {
            data.database.gymDao().findLive().forEach {
                data.database.gymDao().update(it.copy(deletedAt = MasterDataFixture.NOW))
            }
        }

        assertThat(support(barbell)).containsExactly(GymSupport(null, null, Support.Supported))
    }

    @Test
    fun theResultIsComputedOnTheGivenDispatcher() {
        val dispatches = AtomicInteger()
        val background =
            object : CoroutineDispatcher() {
                override fun dispatch(
                    context: CoroutineContext,
                    block: Runnable,
                ) {
                    dispatches.incrementAndGet()
                    Dispatchers.Default.dispatch(context, block)
                }
            }

        runBlocking { GymSupportReader(data.database, data.preferences, background).observe(setOf(barbell)).first() }

        assertThat(dispatches.get()).isGreaterThan(0)
    }
}
