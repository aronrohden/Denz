package dk.rohden.denz.data.workout

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject

/** The bodyweight in effect at a time, in kilograms, or null while none is known. */
fun interface BodyweightLookup {
    fun asOf(
        instant: Instant,
        zone: ZoneId,
    ): Double?
}

/** Where volume gets bodyweight from. `body-metrics` binds it to its timeline. */
interface BodyweightSource {
    fun observeLookup(): Flow<BodyweightLookup>
}

class NoBodyweight
    @Inject
    constructor() : BodyweightSource {
        override fun observeLookup(): Flow<BodyweightLookup> = flowOf(BodyweightLookup { _, _ -> null })
    }
