package dk.rohden.denz.portable.data

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isLessThan
import dk.rohden.denz.data.program.rows
import dk.rohden.denz.testing.MasterDataFixture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The reference large program, 630 blocks, through the real handlers. */
@RunWith(RobolectricTestRunner::class)
class LargePlanImportTest {
    private val queries = mutableListOf<String>()
    private val data = MasterDataFixture { synchronized(queries) { queries += it } }.apply { seed() }

    @After
    fun close() = data.close()

    @Test
    fun aLargeProgramIsSavedWithEquipmentAndOptionsReadOnce() {
        val plan = data.planLargeProgram()
        synchronized(queries) { queries.clear() }

        val result = runBlocking(Dispatchers.IO) { data.importing.writer.write(plan) }

        val read = synchronized(queries) { queries.toList() }
        val options = read.count { it.startsWith("SELECT") && "FROM exercise_equipment_option" in it }
        assertThat(options).isLessThan(5)
        val id = (result as ImportResult.Saved).receipt.rootId
        val rows = runBlocking { data.database.planDao().rows(id) }
        assertThat(rows.blocks.size).isEqualTo(630)
        assertThat(rows.sets.size).isEqualTo(3_780)
    }
}
