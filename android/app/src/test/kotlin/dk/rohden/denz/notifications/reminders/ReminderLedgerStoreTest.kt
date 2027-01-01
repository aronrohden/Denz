package dk.rohden.denz.notifications.reminders

import androidx.datastore.preferences.core.edit
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.MemoryDataStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test

class ReminderLedgerStoreTest {
    private val dataStore = MemoryDataStore()
    private val ledgers = ReminderLedgerStore(dataStore)

    @Test
    fun malformedTextCountsAsAnEmptyLedgerThatCanBeWrittenAgain() =
        runTest {
            listOf("{{", "null", "[]", """{"posts":{"x":1}}""", """{"reminded":"all"}""").forEach { text ->
                dataStore.edit { it[ReminderLedgerStore.KEY] = text }

                assertThat(ledgers.ledger.first(), text).isEqualTo(ReminderLedger())
                ledgers.update { it.reminderPosted(1, setOf("session")) }
                assertThat(ledgers.ledger.first().posts, text).isEqualTo(mapOf(1L to 1))
            }
        }
}
