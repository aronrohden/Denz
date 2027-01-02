package dk.rohden.denz.data.progress

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import assertk.assertThat
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import dk.rohden.denz.domain.progress.MilestoneKind.DISTANCE
import dk.rohden.denz.domain.progress.MilestoneKind.VOLUME
import dk.rohden.denz.testing.HookedDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class MilestoneStoreTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { folder.root.resolve("state.preferences_pb") }

    private suspend fun stored(block: suspend (MilestoneStore) -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val store = PreferenceDataStoreFactory.create(scope = scope) { file }
        block(MilestoneStore(HookedDataStore(store)))
        scope.coroutineContext.job.cancelAndJoin()
    }

    private suspend fun MilestoneStore.mark(kind: dk.rohden.denz.domain.progress.MilestoneKind = VOLUME) =
        observe().first()[kind]

    @Test
    fun theFirstRecordIsSilentAndAHigherOneIsCelebratedUntilDismissed() =
        runBlocking {
            stored { store ->
                assertThat(store.observe().first()).isEmpty()

                store.record(mapOf(VOLUME to 7, DISTANCE to -1))

                assertThat(store.mark()).isEqualTo(MilestoneMark(7, 7))
                assertThat(store.mark(DISTANCE)).isEqualTo(MilestoneMark(-1, -1))
                store.record(mapOf(VOLUME to 8, DISTANCE to 0))
                assertThat(store.mark()?.isCelebrating).isEqualTo(true)
                assertThat(store.mark(DISTANCE)).isEqualTo(MilestoneMark(0, -1))
                store.dismiss(VOLUME, 8)
                assertThat(store.mark()?.isCelebrating).isEqualTo(false)
            }
        }

    @Test
    fun whatWasCelebratedIsKeptAndNeverLowered() =
        runBlocking {
            stored { store ->
                store.record(mapOf(VOLUME to 4))
                store.record(mapOf(VOLUME to 5))
                store.dismiss(VOLUME, 5)
            }
            stored { store ->
                store.record(mapOf(VOLUME to 4))
                store.record(mapOf(VOLUME to 5))

                assertThat(store.mark()).isEqualTo(MilestoneMark(5, 5))
            }
        }

    @Test
    fun aWriteThatFailsLeavesTheCelebrationToBeDismissedAgain() =
        runBlocking {
            var failing = false
            val store =
                MilestoneStore(
                    object : DataStore<Preferences> {
                        private var stored = emptyPreferences()
                        override val data: Flow<Preferences> get() = flowOf(stored)

                        override suspend fun updateData(
                            transform: suspend (t: Preferences) -> Preferences,
                        ): Preferences {
                            if (failing) throw IOException("full")
                            return transform(stored).also { stored = it }
                        }
                    },
                )
            store.record(mapOf(VOLUME to 0))
            store.record(mapOf(VOLUME to 1))
            failing = true

            store.dismiss(VOLUME, 1)
            assertThat(store.mark()?.isCelebrating == true).isTrue()

            failing = false
            store.dismiss(VOLUME, 1)
            assertThat(store.mark()?.isCelebrating == true).isFalse()
        }
}
