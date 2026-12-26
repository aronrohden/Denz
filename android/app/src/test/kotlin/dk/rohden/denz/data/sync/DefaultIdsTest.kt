package dk.rohden.denz.data.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import org.junit.Test
import java.util.UUID

class DefaultIdsTest {
    @Test
    fun theSameTableAndKeyAlwaysGiveTheSameId() {
        // Computed outside the app (SHA-1 of the namespace and "muscle_group:muscle.chest"); it must never change.
        assertThat(DefaultIds.of("muscle_group", "muscle.chest")).isEqualTo("8a298ac5-e023-5dc1-8447-075c68a2ea0a")
    }

    @Test
    fun anotherKeyOrTableGivesAnotherId() {
        val chest = DefaultIds.of("muscle_group", "muscle.chest")

        assertThat(DefaultIds.of("muscle_group", "muscle.calves")).isNotEqualTo(chest)
        assertThat(DefaultIds.of("equipment", "muscle.chest")).isNotEqualTo(chest)
    }

    @Test
    fun theIdIsANameBasedUuidOfVersionFive() {
        val id = UUID.fromString(DefaultIds.of("muscle_group", "muscle.abs"))

        assertThat(id.version()).isEqualTo(5)
        assertThat(id.variant()).isEqualTo(2)
    }
}
