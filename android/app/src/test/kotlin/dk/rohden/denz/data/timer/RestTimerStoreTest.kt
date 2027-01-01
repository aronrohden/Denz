package dk.rohden.denz.data.timer

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.domain.timer.RestTimer
import dk.rohden.denz.testing.HookedDataStore
import dk.rohden.denz.testing.MasterDataFixture.Companion.NOW
import dk.rohden.denz.testing.MemoryDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RestTimerStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private var scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val file by lazy { File(folder.root, "device_state.preferences_pb") }
    private var dataStore = open()
    private var timers = RestTimerStore(dataStore)
    private val timer = RestTimer("press-1:1", "resting", "press-1", NOW, NOW.plusSeconds(90), 90)

    private fun open() = HookedDataStore(PreferenceDataStoreFactory.create(scope = scope) { file })

    private fun restart() {
        close()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        dataStore = open()
        timers = RestTimerStore(dataStore)
    }

    @After
    fun close() = runBlocking { checkNotNull(scope.coroutineContext[Job]).cancelAndJoin() }

    private fun save(timer: RestTimer?) = runBlocking { timers.save(timer) }

    private fun loadAt(seconds: Long) = runBlocking { timers.load(NOW.plusSeconds(seconds)) }

    private fun storedText() = runBlocking { dataStore.data.first()[RestTimerStore.KEY] }

    private fun loadText(text: String): RestTimer? {
        val stored = MemoryDataStore()
        return runBlocking {
            stored.edit { it[RestTimerStore.KEY] = text }
            RestTimerStore(stored).load(NOW.plusSeconds(1))
        }
    }

    @Test
    fun aRunningRestIsReadBackAfterTheFileIsReopened() {
        save(timer)

        restart()

        assertThat(loadAt(45)).isEqualTo(timer)
    }

    @Test
    fun aRestIsReadForFiveMinutesAfterItsEndSoThatTheEndCanBeTold() {
        save(timer)

        assertThat(loadAt(90)).isEqualTo(timer)
        assertThat(loadAt(390)).isEqualTo(timer)
        assertThat(loadAt(391)).isNull()
    }

    @Test
    fun aRestThatIsSignalledOrRemovedIsNone() {
        save(timer)

        save(timer.copy(alerted = true))
        assertThat(loadAt(1)).isNull()

        save(null)
        assertThat(storedText()).isNull()
        assertThat(loadAt(1)).isNull()
    }

    @Test
    fun aRestLongerThanTenMinutesOrEndingFurtherAheadIsDropped() {
        save(timer.copy(endsAt = NOW.plusSeconds(601), lengthSeconds = 601))
        assertThat(loadAt(1)).isNull()

        save(timer)
        // The clock moved back an hour.
        assertThat(loadAt(-3_600)).isNull()
    }

    @Test
    fun textThatIsNotExactlyARestIsNone() {
        save(timer)
        val valid = checkNotNull(storedText())
        assertThat(loadText(valid)).isEqualTo(timer)

        listOf(
            "",
            "not json",
            "{}",
            valid.dropLast(1),
            valid.replaceFirst("{", """{"extra":1,"""),
            valid.replace(""""lengthSeconds":90""", """"lengthSeconds":"ninety""""),
            valid.replace(""""lengthSeconds":90""", """"lengthSeconds":0"""),
        ).forEach { assertThat(loadText(it), it).isNull() }
    }
}
