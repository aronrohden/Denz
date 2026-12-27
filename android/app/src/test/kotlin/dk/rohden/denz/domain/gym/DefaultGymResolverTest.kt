package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test
import java.time.Instant

class DefaultGymResolverTest {
    private val older = GymCandidate("b", Instant.ofEpochSecond(1))
    private val newer = GymCandidate("a", Instant.ofEpochSecond(2))

    @Test
    fun theChosenGymIsTheDefaultWhileItIsThere() {
        assertThat(DefaultGymResolver.resolve(listOf(older, newer), "a")).isEqualTo(DefaultGym.Stored("a"))
    }

    @Test
    fun withoutAChoiceTheOldestGymIsTheDefault() {
        assertThat(DefaultGymResolver.resolve(listOf(newer, older), null)).isEqualTo(DefaultGym.Stored("b"))
    }

    @Test
    fun aChosenGymThatIsGoneGivesTheOldestGym() {
        assertThat(DefaultGymResolver.resolve(listOf(newer, older), "gone")).isEqualTo(DefaultGym.Stored("b"))
    }

    @Test
    fun gymsOfTheSameAgeAreDecidedById() {
        val twin = older.copy(id = "a")

        assertThat(DefaultGymResolver.resolve(listOf(older, twin), null)).isEqualTo(DefaultGym.Stored("a"))
    }

    @Test
    fun withNoGymsTheDefaultIsTheVirtualGym() {
        assertThat(DefaultGymResolver.resolve(emptyList(), "gone")).isEqualTo(DefaultGym.Virtual)
    }
}
