package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isBetween
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.domain.portable.PortableJson
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.accepted
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import kotlin.time.measureTimedValue

/** The design's targets are for the reference device; a test machine gets this much more. */
private const val SLACK = 5

@RunWith(RobolectricTestRunner::class)
class ImportTimingTest {
    private val data = MasterDataFixture().apply { seed() }

    @After
    fun close() = data.close()

    @Test
    fun aFileOfAMebibyteReachesThePreviewInTime() {
        val bytes = PortableJson.encode(largeFile())
        assertThat(bytes.size).isBetween(700_000, 1_048_576)
        // The first run also loads and compiles the code, which the app has done at its start.
        accepted(bytes)

        val (plan, taken) =
            measureTimedValue {
                runBlocking(Dispatchers.IO) { data.importing.planner.plan(accepted(bytes)) }
            }

        assertThat(plan.root.name).isEqualTo("Loaded carry number 0")
        assertThat(taken).isLessThan(1.seconds * SLACK)
    }

    @Test
    fun aThousandExercisesAreSavedInTime() {
        val (importing, plan) = data.planAllExercises()

        val taken = measureTime { runBlocking(Dispatchers.IO) { importing.writer.write(plan) } }

        assertThat(data.storedExercises().count { it.movement.startsWith("Loaded carry") })
            .isEqualTo(LARGE_FILE_EXERCISES)
        assertThat(taken).isLessThan(2.seconds * SLACK)
    }
}
