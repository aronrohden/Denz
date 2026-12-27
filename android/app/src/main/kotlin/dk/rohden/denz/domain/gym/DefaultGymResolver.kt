package dk.rohden.denz.domain.gym

import java.time.Instant

/** A live gym, as far as choosing the default needs it. */
data class GymCandidate(
    val id: String,
    val createdAt: Instant,
)

sealed interface DefaultGym {
    data class Stored(
        val id: String,
    ) : DefaultGym

    /** Stands in when there is no gym: everything is available. It has no row and is never listed. */
    data object Virtual : DefaultGym
}

/** The gym in effect as the default. It is derived on every read and never written back. */
object DefaultGymResolver {
    private val oldestFirst = compareBy<GymCandidate> { it.createdAt }.thenBy { it.id }

    /** [gyms] are the live ones, [chosenId] the user's stored choice. */
    fun resolve(
        gyms: List<GymCandidate>,
        chosenId: String?,
    ): DefaultGym {
        val gym = gyms.firstOrNull { it.id == chosenId } ?: gyms.minWithOrNull(oldestFirst)
        return if (gym == null) DefaultGym.Virtual else DefaultGym.Stored(gym.id)
    }
}
