package dk.rohden.denz.data.program

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.each
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.data.sync.DefaultIds
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.data.sync.isPristine
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.portable.data.DEFAULT_CONTENT_VERSION
import dk.rohden.denz.testing.DEMO_CREDIT
import dk.rohden.denz.testing.DEMO_PROGRAM
import dk.rohden.denz.testing.DEMO_PROGRAM_ID
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.MasterDataFixture.Companion.optionId
import dk.rohden.denz.testing.defaultBundle
import dk.rohden.denz.testing.demoBundle
import dk.rohden.denz.testing.programRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant

private val PLAN_TABLES =
    listOf("program", "program_phase", "program_day", "program_session", "program_block", "program_set")

/** The default programs as the default content adds them. */
@RunWith(RobolectricTestRunner::class)
class DefaultProgramContentTest {
    private val data = MasterDataFixture()

    @After
    fun close() = data.close()

    private fun tree(): Program =
        checkNotNull(runBlocking { data.programRepository.observeTree(DEMO_PROGRAM_ID).first() })

    private fun <T> query(
        sql: String,
        read: (android.database.Cursor) -> T,
    ): List<T> =
        data.database.openHelper.readableDatabase
            .query(sql)
            .use { cursor -> generateSequence { if (cursor.moveToNext()) read(cursor) else null }.toList() }

    private fun count(table: String) = query("SELECT COUNT(*) FROM $table") { it.getInt(0) }.single()

    private fun counts() = PLAN_TABLES.associateWith(::count)

    private fun keys(table: String) = query("SELECT default_key FROM $table ORDER BY default_key") { it.getString(0) }

    @Test
    fun theFirstLaunchAddsTheDemoProgramWithIdsFromItsKeys() {
        data.importer(demoBundle()).start()
        data.awaitWrites()

        val row = checkNotNull(data.programRow(DEMO_PROGRAM_ID))
        assertThat(listOf(row.name, row.defaultKey, row.creditName, row.lifecycle))
            .containsExactly(DEMO_PROGRAM, "program.demo", DEMO_CREDIT, "draft")
        assertThat(listOf(row.nameChangedAt, row.lifecycleChangedAt, row.defaultKeyChangedAt, row.creditNameChangedAt))
            .each { it.isEqualTo(Instant.EPOCH) }

        assertThat(keys("program_phase")).containsExactly("program.demo/p1", "program.demo/p2")
        assertThat(keys("program_day"))
            .containsExactly("program.demo/p1/d1", "program.demo/p1/d2", "program.demo/p2/d1")
        assertThat(keys("program_session"))
            .containsExactly("program.demo/p1/d1/s1", "program.demo/p2/d1/s1")
        assertThat(keys("program_block"))
            .containsExactly("program.demo/p1/d1/s1/b1", "program.demo/p2/d1/s1/b1")
        assertThat(keys("program_set")).containsExactly(
            "program.demo/p1/d1/s1/b1/x1",
            "program.demo/p1/d1/s1/b1/x2",
            "program.demo/p1/d1/s1/b1/x3",
            "program.demo/p2/d1/s1/b1/x1",
        )

        val (base, peak) = tree().phases
        assertThat(base.id).isEqualTo(DefaultIds.of("program_phase", "program.demo/p1"))
        assertThat(listOf(base.name, base.gapDays, peak.name)).containsExactly("Base", 2, "Peak")
        assertThat(base.days.map { it.rest }).containsExactly(false, true)
        val push =
            base.days
                .first()
                .sessions
                .single()
        assertThat(push.timeOfDayMinutes).isEqualTo(420)
        val press = push.blocks.single()
        assertThat(press.id).isEqualTo(DefaultIds.of("program_block", "program.demo/p1/d1/s1/b1"))
        assertThat(press.exerciseId).isEqualTo(exerciseId("chest_press"))
        assertThat(press.optionId).isEqualTo(optionId("chest_press", "dumbbell", "per_hand"))
        assertThat(press.sets.map { it.id })
            .containsExactly(
                *(1..3).map { DefaultIds.of("program_set", "program.demo/p1/d1/s1/b1/x$it") }.toTypedArray(),
            )

        // Nothing of it is ever uploaded.
        val store = SyncRowStore(data.database)
        val registry = SyncRegistry()
        runBlocking(Dispatchers.IO) {
            PLAN_TABLES.forEach { table ->
                val type = checkNotNull(registry.find(table))
                val ids = query("SELECT id FROM $table") { it.getString(0) }
                ids.forEach { assertThat(checkNotNull(store.find(type, it)).isPristine(type), name = table).isTrue() }
            }
        }
        assertThat(data.storedPrograms()).isEmpty()
    }

    @Test
    fun anUpdatedAppAddsTheDemoProgramAndKeepsTheUsersPrograms() {
        data.seed(defaultBundle())
        data.insert(programRow("own", "Mine"))
        assertThat(data.programRow(DEMO_PROGRAM_ID)).isEqualTo(null)

        data.seed(demoBundle(version = DEFAULT_CONTENT_VERSION + 1))

        assertThat(data.programRow(DEMO_PROGRAM_ID)).isNotNull()
        assertThat(data.storedPrograms().map { it.name }).containsExactlyInAnyOrder("Mine")
    }

    @Test
    fun aRestartAddsTheDemoProgramNoSecondTime() {
        data.seed(demoBundle())
        val counts = counts()
        val row = data.programRow(DEMO_PROGRAM_ID)

        data.seed(demoBundle())
        data.seed(demoBundle(version = DEFAULT_CONTENT_VERSION + 1))

        assertThat(counts()).isEqualTo(counts)
        assertThat(data.programRow(DEMO_PROGRAM_ID)).isEqualTo(row)
    }

    @Test
    fun aLaterBundleAddsNothingToADeletedOrChangedDefaultProgram() {
        data.seed(demoBundle())
        val row = checkNotNull(data.programRow(DEMO_PROGRAM_ID))
        data.update(row.copy(name = "Kept", deletedAt = MasterDataFixture.NOW))
        val counts = counts()

        data.seed(demoBundle(version = DEFAULT_CONTENT_VERSION + 1))

        val stored = checkNotNull(data.programRow(DEMO_PROGRAM_ID))
        assertThat(stored.name).isEqualTo("Kept")
        assertThat(stored.deletedAt).isEqualTo(MasterDataFixture.NOW)
        assertThat(counts()).isEqualTo(counts)
    }
}
