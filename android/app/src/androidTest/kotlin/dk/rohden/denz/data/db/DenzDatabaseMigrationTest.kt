package dk.rohden.denz.data.db

import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DenzDatabaseMigrationTest {
    @get:Rule
    val helper =
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(),
            DenzDatabase::class.java,
        )

    @Test
    fun opensCommittedVersionOneSchemaAsMigrationBaseline() {
        val database = helper.createDatabase(TEST_DATABASE_NAME, 1)
        try {
            val tableNames =
                database.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
                    buildSet {
                        while (cursor.moveToNext()) {
                            add(cursor.getString(0))
                        }
                    }
                }

            assertThat(database.version).isEqualTo(1)
            assertThat(tableNames.containsAll(setOf("user_profile", "user_preferences"))).isTrue()
        } finally {
            database.close()
        }
    }

    private companion object {
        const val TEST_DATABASE_NAME = "migration-test"
    }
}
