package dk.rohden.denz.exercises.ui

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.masterdata.EquipmentRepository
import dk.rohden.denz.data.masterdata.ExerciseOptionRepository
import dk.rohden.denz.data.masterdata.ExerciseRepository
import dk.rohden.denz.data.masterdata.MuscleGroupRepository
import dk.rohden.denz.data.masterdata.StarterSet
import dk.rohden.denz.data.masterdata.StarterSetSeeder
import dk.rohden.denz.data.masterdata.VariationRepository
import dk.rohden.denz.data.sync.isDirty
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.testing.AccountFixture
import dk.rohden.denz.testing.MasterDataFixture.Companion.defaultId
import dk.rohden.denz.testing.MasterDataFixture.Companion.equipmentId
import dk.rohden.denz.testing.MasterDataFixture.Companion.exerciseId
import dk.rohden.denz.testing.NoSharing
import dk.rohden.denz.testing.ViewModelHarness
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger

/** The exercise library on a device that is offline and signed out, over storage that outlives the process. */
@RunWith(RobolectricTestRunner::class)
class ExerciseLibraryOfflineTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val clock = MovingClock()
    private lateinit var account: AccountFixture
    private val harness = ViewModelHarness { awaitWrites() }
    private val ids = AtomicInteger()
    private var editors = 0

    @Before
    fun open() {
        account = AccountFixture(folder.root, clock)
        account.online = false
    }

    @After
    fun close() {
        harness.close()
        account.close()
    }

    // Built on each use: a restarted process has a new database and queue.
    private val exercises get() = ExerciseRepository(context, account.database, account.queue, clock, emptySet())

    private fun awaitWrites() = runBlocking(Dispatchers.IO) { account.drain() }

    private fun seed() =
        runBlocking(Dispatchers.IO) {
            StarterSetSeeder(context, StarterSet(), account.database, account.dataStore, account.queue, clock).seed()
        }

    private fun editor(exerciseId: String? = null): ExerciseEditorViewModel {
        val viewModel =
            harness.register(
                "editor-${editors++}",
                ExerciseEditorViewModel(
                    exercises,
                    VariationRepository(account.database, account.queue, clock),
                    MuscleGroupRepository(account.database, account.queue, clock),
                    EquipmentRepository(account.database, account.queue, clock),
                    ExerciseOptionRepository(account.database, account.queue, clock, emptySet()),
                    SavedStateHandle(listOfNotNull(exerciseId?.let { "exerciseId" to it }).toMap()),
                    IdGenerator { "offline-${ids.incrementAndGet()}" },
                    Dispatchers.Default,
                    NoSharing,
                ),
            )
        harness.awaitTrue { viewModel.uiState.value.loaded }
        return viewModel
    }

    private fun found(query: String) =
        runBlocking(Dispatchers.IO) { indexLibrary(exercises.observe().first()) }
            .matching(query, ExerciseFilters())
            .rows
            .map { it.name.full }

    private fun own() =
        runBlocking(Dispatchers.IO) { account.database.exerciseDao().findLive() }.single { it.defaultKey == null }

    private fun ownOptions() =
        runBlocking(Dispatchers.IO) {
            account.database
                .exerciseOptionDao()
                .findLive()
                .filter { it.exerciseId == own().id }
        }

    private fun starter(slug: String) =
        checkNotNull(
            runBlocking(Dispatchers.IO) {
                account.database.exerciseDao().findByIdIncludingDeleted(exerciseId(slug))
            },
        )

    @Test
    fun creatingTaggingAddingOptionsAndSearchingWorkAtOnce() {
        seed()
        assertThat(account.repository.state.value).isEqualTo(AccountState.SignedOut)
        val viewModel = editor()

        // Each step is on screen as soon as it is made, without waiting for anything.
        viewModel.changeMovement("Landmine Press")
        assertThat(viewModel.uiState.value.name.full).isEqualTo("Landmine Press")
        viewModel.muscles.choose(defaultId("chest"), 0)
        assertThat(
            viewModel.uiState.value.muscles
                .map { it.label },
        ).containsExactly("Chest")
        viewModel.options.add(equipmentId("barbell"))
        assertThat(
            viewModel.uiState.value.options
                .map { it.fullName },
        ).containsExactly("Barbell Landmine Press")
        harness.settle()

        assertThat(found("landmine")).containsExactly("Landmine Press")
        assertThat(own().primaryMuscleId).isEqualTo(defaultId("chest"))
        assertThat(ownOptions().single().equipmentId).isEqualTo(equipmentId("barbell"))
        assertThat(account.meApiRequests.get()).isEqualTo(0)
    }

    @Test
    fun changesStayMarkedForUploadOverRestartsOnLaterDays() {
        seed()
        val created = editor()
        created.changeMovement("Landmine Press")
        created.options.add(equipmentId("barbell"))
        created.options.add(equipmentId("dumbbell"))
        harness.settle()
        created.options.removals.remove(
            created.uiState.value.options
                .last()
                .id,
        )
        editor(exerciseId("deadlift")).settings.setCooldown(180)
        awaitWrites()
        harness.store.clear()

        repeat(2) {
            clock.now += Duration.ofDays(2)
            account.restart()
        }

        assertThat(account.repository.state.value).isEqualTo(AccountState.SignedOut)
        assertThat(own().movement).isEqualTo("Landmine Press")
        assertThat(own().isDirty()).isTrue()
        assertThat(ownOptions().single().equipmentId).isEqualTo(equipmentId("barbell"))
        assertThat(ownOptions().single().isDirty()).isTrue()
        val removed =
            runBlocking(Dispatchers.IO) {
                account.database.exerciseOptionDao().findByIdIncludingDeleted("offline-3")
            }
        assertThat(checkNotNull(removed).deletedAt).isNotNull()
        assertThat(removed.isDirty()).isTrue()
        assertThat(starter("deadlift").cooldownSeconds).isEqualTo(180.0)
        assertThat(starter("deadlift").isDirty()).isTrue()
    }
}

private class MovingClock : Clock() {
    var now: Instant = Instant.parse("2026-12-20T08:00:00Z")

    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}
