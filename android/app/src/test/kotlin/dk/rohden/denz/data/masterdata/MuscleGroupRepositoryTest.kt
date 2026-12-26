package dk.rohden.denz.data.masterdata

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.testing.MasterDataFixture
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class MuscleGroupRepositoryTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    private fun save(
        id: String,
        name: String,
        hours: Int = 48,
    ) {
        data.repository.saveName(id, name, hours)
        data.awaitWrites()
    }

    private fun setHours(
        id: String,
        hours: Int,
    ) {
        data.repository.setRecoveryHours(id, hours)
        data.awaitWrites()
    }

    @Test
    fun aNewGroupIsStoredAsTheUsersOwnAndWaitsForUpload() {
        save("own", " Serratus ")

        val group = checkNotNull(data.row("own"))
        assertThat(group.name).isEqualTo("Serratus")
        assertThat(group.recoverySeconds).isEqualTo(172_800.0)
        assertThat(group.defaultKey).isNull()
        assertThat(group.archived).isEqualTo(false)
        assertThat(group.localRevision).isEqualTo(1L)
        assertThat(group.syncedRevision).isEqualTo(0L)
    }

    @Test
    fun renamingChangesOnlyTheNameAndItsChangeTime() {
        save("own", "Serratus")

        save("own", "Serratus anterior")

        val group = checkNotNull(data.row("own"))
        assertThat(group.name).isEqualTo("Serratus anterior")
        assertThat(group.nameChangedAt).isEqualTo(MasterDataFixture.NOW.plusMillis(1))
        assertThat(group.recoverySecondsChangedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(group.localRevision).isEqualTo(2L)
    }

    @Test
    fun anInvalidOrUsedNameIsNotStored() {
        save("own", "Serratus")

        save("other", "serratus ")
        save("third", "a".repeat(41))
        save("own", "  ")

        assertThat(data.stored().map { it.name }).containsExactly("Serratus")
    }

    @Test
    fun aDeletedGroupIsNotBroughtBackByAWrite() {
        save("own", "Serratus")
        data.delete("Serratus")

        save("own", "Serratus")
        setHours("own", 24)

        assertThat(data.stored()).isEmpty()
        assertThat(data.row("own")).isNotNull()
        assertThat(checkNotNull(data.row("own")).recoverySeconds).isEqualTo(172_800.0)
    }

    @Test
    fun theRecoveryPeriodIsStoredInSeconds() {
        save("own", "Serratus")

        setHours("own", 72)

        val group = checkNotNull(data.row("own"))
        assertThat(group.recoverySeconds).isEqualTo(259_200.0)
        assertThat(group.recoverySecondsChangedAt).isEqualTo(MasterDataFixture.NOW.plusMillis(1))
    }

    @Test
    fun anUnchangedRecoveryPeriodWritesNothing() {
        save("own", "Serratus")

        setHours("own", 48)

        assertThat(checkNotNull(data.row("own")).localRevision).isEqualTo(1L)
    }

    @Test
    fun aRecoveryPeriodForAGroupThatIsNotThereAddsNothing() {
        setHours("own", 72)

        assertThat(data.row("own")).isNull()
    }
}
