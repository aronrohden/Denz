package dk.rohden.denz.portable.data

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.annotation.Config
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset

// Not the app's own Application: its startup work opens denz.db in the background, over the file a test writes there.
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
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

    @Test
    fun writingAlsoRemovesTheFilesOlderThanADay() =
        runBlocking {
            cache.write(byteArrayOf(1))
            val old = cachedImports().single()
            old.setLastModified(now.minus(Duration.ofHours(25)).toEpochMilli())

            val name = cache.write(byteArrayOf(2))

            assertThat(cachedImports().map { it.name }).containsExactly(name)
        }

    @Test
    fun aNameThatTheAppDidNotChooseIsNeitherReadNorDeleted() =
        runBlocking {
            cache.write(byteArrayOf(1))
            val context = ApplicationProvider.getApplicationContext<Context>()
            val database = context.getDatabasePath("denz.db")
            database.parentFile?.mkdirs()
            database.writeText("data")
            val name = "../../databases/denz.db"
            assertThat(File(context.cacheDir, "import/$name").canonicalFile).isEqualTo(database.canonicalFile)

            assertThat(cache.read(name)).isNull()
            cache.delete(name)

            assertThat(database.readText()).isEqualTo("data")
        }
}
