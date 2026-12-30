package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isBetween
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LargeImportTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    // The file shares one exercise, and the others are dropped as unused only after all of them have been checked.
    @Test
    fun aFileOfAMebibyteReachesThePreview() {
        val bytes = PortableJson.encode(largeFile())
        assertThat(bytes.size).isBetween(700_000, 1_048_576)

        val plan = runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(bytes)) }

        assertThat(plan.root.name).isEqualTo("Loaded carry number 0")
    }

    // No shared file holds this many exercises that are used yet, so a unit that uses them all stands in.
    @Test
    fun aThousandExercisesAreSaved() {
        val (importing, plan) = data.planAllExercises()

        runBlocking(Dispatchers.IO) { importing.writer.write(plan) }

        assertThat(data.storedExercises().count { it.movement.startsWith("Loaded carry") })
            .isEqualTo(LARGE_FILE_EXERCISES)
    }
}
