package dk.rohden.denz.data.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import org.junit.Test
import java.util.UUID

private const val GYM_ID = "0b6f7c1e-4d0a-4a53-9d1e-1f2a3b4c5d6e"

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
    fun aDerivedIdIsTheSameForTheSameParts() {
        // Computed outside the app (SHA-1 of the namespace and "gym_plate:<gym id>:2500"); it must never change.
        assertThat(DefaultIds.derived("gym_plate", GYM_ID, "2500")).isEqualTo("179969cc-f634-55dd-b11f-85f432797fca")
    }

    @Test
    fun anotherPartTableOrOrderGivesAnotherDerivedId() {
        val plate = DefaultIds.derived("gym_plate", GYM_ID, "2500")

        assertThat(DefaultIds.derived("gym_plate", GYM_ID, "1250")).isNotEqualTo(plate)
        assertThat(DefaultIds.derived("gym_equipment", GYM_ID, "2500")).isNotEqualTo(plate)
        assertThat(DefaultIds.derived("gym_plate", "2500", GYM_ID)).isNotEqualTo(plate)
    }

    @Test
    fun aDerivedIdIsANameBasedUuidOfVersionFive() {
        val id = UUID.fromString(DefaultIds.derived("gym_equipment", GYM_ID, "bar"))

        assertThat(id.version()).isEqualTo(5)
        assertThat(id.variant()).isEqualTo(2)
    }

    @Test
    fun theIdIsANameBasedUuidOfVersionFive() {
        val id = UUID.fromString(DefaultIds.of("muscle_group", "muscle.abs"))

        assertThat(id.version()).isEqualTo(5)
        assertThat(id.variant()).isEqualTo(2)
    }
}
