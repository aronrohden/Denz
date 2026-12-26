package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.testing.cachedImports
import dk.rohden.denz.testing.importCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
class ImportCacheTest {
    private val now = Instant.parse("2026-01-02T12:00:00Z")
    private val cache = importCache(Dispatchers.Unconfined, Clock.fixed(now, ZoneOffset.UTC))

    @Test
    fun bytesAreKeptUnderANameTheAppChoosesUntilTheyAreDeleted() =
        runBlocking {
            val name = checkNotNull(cache.write("abc".encodeToByteArray()))

            assertThat(name).isEqualTo("cached-1.json")
            assertThat(cache.read(name)?.decodeToString()).isEqualTo("abc")
            cache.delete(name)
            assertThat(cache.read(name)).isNull()
            assertThat(cachedImports()).isEmpty()
        }

    @Test
    fun filesOlderThanADayAreRemoved() =
        runBlocking {
            cache.write(byteArrayOf(1))
            cache.write(byteArrayOf(2))
            val (old, fresh) = cachedImports().sortedBy { it.name }
            old.setLastModified(now.minus(Duration.ofHours(25)).toEpochMilli())
            fresh.setLastModified(now.minus(Duration.ofHours(23)).toEpochMilli())

            cache.removeOld()

            assertThat(cachedImports().map { it.name }).containsExactly(fresh.name)
        }
}
