package dk.rohden.denz.di

import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Test
import java.util.UUID

class RandomUuidGeneratorTest {
    @Test
    fun independentOfflineDevicesGenerateUniqueRandomUuidIds() {
        val firstDevice = RandomUuidGenerator()
        val secondDevice = RandomUuidGenerator()
        val firstBatch = List(BATCH_SIZE) { UUID.fromString(firstDevice.newId()) }
        val secondBatch = List(BATCH_SIZE) { UUID.fromString(secondDevice.newId()) }

        assertThat(firstBatch.toSet().size).isEqualTo(BATCH_SIZE)
        assertThat(secondBatch.toSet().size).isEqualTo(BATCH_SIZE)
        assertThat(firstBatch.toSet().intersect(secondBatch.toSet())).isEmpty()
        assertThat(firstBatch.all { it.version() == 4 && it.variant() == 2 }).isEqualTo(true)
        assertThat(secondBatch.all { it.version() == 4 && it.variant() == 2 }).isEqualTo(true)
    }

    private companion object {
        const val BATCH_SIZE = 10_000
    }
}
