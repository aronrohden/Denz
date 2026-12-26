package dk.rohden.denz.data.masterdata

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.exercise.PbThreshold
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The PB qualifying threshold of the equipment options. */
@RunWith(RobolectricTestRunner::class)
class PbThresholdRepositoryTest {
    private val data = MasterDataFixture()
    private val options = data.optionRepository
    private val barbell = optionId("chest_press", "barbell", "total_incl_bar")
    private val dumbbell = optionId("chest_press", "dumbbell", "per_hand")
    private val treadmill = optionId("running", "treadmill", "bodyweight")

    @Before
    fun seed() = data.seed()

    @After
    fun close() = data.close()

    private fun row(id: String) = checkNotNull(data.optionRow(id))

    private fun threshold(
        id: String,
        slug: String = "chest_press",
    ) = data
        .library()
        .exercises
        .first { it.id == exerciseId(slug) }
        .options
        .first { it.id == id }
        .pbThreshold

    @Test
    fun anOwnMinimumIsPerOptionAndUseDefaultFollowsTheGlobalOneAgain() {
        assertThat(threshold(barbell)).isEqualTo(PbThreshold.MinReps(1, followsDefault = true))

        options.setPbMinReps(barbell, 8)
        data.awaitWrites()

        assertThat(row(barbell).pbMinReps).isEqualTo(8)
        assertThat(row(barbell).localRevision).isEqualTo(2L)
        assertThat(threshold(barbell)).isEqualTo(PbThreshold.MinReps(8, followsDefault = false))
        assertThat(threshold(dumbbell)).isEqualTo(PbThreshold.MinReps(1, followsDefault = true))

        options.setPbMinReps(barbell, null)
        data.awaitWrites()

        assertThat(row(barbell).pbMinReps).isNull()
        assertThat(threshold(barbell)).isEqualTo(PbThreshold.MinReps(1, followsDefault = true))
    }

    @Test
    fun optionsThatFollowTheDefaultChangeWithItAndTheOthersDoNot() {
        options.setPbMinReps(dumbbell, 8)
        data.awaitWrites()

        data.usePbMinReps(5)

        assertThat(threshold(barbell)).isEqualTo(PbThreshold.MinReps(5, followsDefault = true))
        assertThat(threshold(dumbbell)).isEqualTo(PbThreshold.MinReps(8, followsDefault = false))
        assertThat(row(barbell).pbMinReps).isNull()
    }

    @Test
    fun aMinimumDistanceIsStoredInMetresAndNoneCountsAnyDistance() {
        assertThat(threshold(treadmill, "running")).isEqualTo(PbThreshold.MinDistance(null))

        options.setPbMinDistance(treadmill, 5000.0)
        data.awaitWrites()

        assertThat(row(treadmill).pbMinDistanceM).isEqualTo(5000.0)
        assertThat(threshold(treadmill, "running")).isEqualTo(PbThreshold.MinDistance(5000.0))

        options.setPbMinDistance(treadmill, null)
        data.awaitWrites()

        assertThat(row(treadmill).pbMinDistanceM).isNull()
    }

    @Test
    fun durationRepsAndDistanceOptionsHaveNoThreshold() {
        val types = setOf("plank", "crunch", "walking").map(::exerciseId)

        val thresholds =
            data
                .library()
                .exercises
                .filter { it.id in types }
                .flatMap { it.options }
                .map { it.pbThreshold }

        assertThat(thresholds.toSet()).isEqualTo(setOf(null))
    }

    @Test
    fun valuesOutsideTheRangeAreNotStored() {
        val before = row(barbell)

        assertFailure { options.setPbMinReps(barbell, 0) }
        assertFailure { options.setPbMinReps(barbell, 51) }
        assertFailure { options.setPbMinDistance(barbell, -1.0) }
        data.awaitWrites()

        assertThat(row(barbell)).isEqualTo(before)
    }
}
