package dk.rohden.denz.testing

import android.app.Activity
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.data.sync.FieldKind
import dk.rohden.denz.data.sync.FieldSpec
import dk.rohden.denz.data.sync.LocalRow
import dk.rohden.denz.data.sync.SyncEntityType
import dk.rohden.denz.data.sync.SyncField
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.data.sync.SyncRowStore
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.sync.data.FirstFrame
import dk.rohden.denz.sync.data.SyncApiFactory
import dk.rohden.denz.sync.data.SyncEngine
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.sync.data.SyncScheduler
import dk.rohden.denz.sync.data.SyncStatusRepository
import dk.rohden.denz.sync.data.UndoWindow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/** As once the app has drawn. */
internal fun drawnFirstFrame() = FirstFrame().apply { report() }

internal val START: Instant = Instant.parse("2026-12-24T10:00:00Z")

internal class MutableClock(
    @Volatile var now: Instant = START,
) : Clock() {
    fun advance(duration: Duration) {
        now += duration
    }

    override fun instant(): Instant = now

    override fun getZone(): ZoneId = ZoneOffset.UTC

    override fun withZone(zone: ZoneId): Clock = this
}

/** A synced type that only tests have, in a table of its own: many rows, ids shared between devices. */
internal val noteType =
    SyncEntityType(
        code = "test_note",
        singleton = false,
        fields =
            listOf(
                FieldSpec("title", FieldKind.TEXT, maxLength = 100),
                FieldSpec("pinned", FieldKind.BOOLEAN),
            ),
    )

internal val registryWithNotes = SyncRegistry(SyncRegistry().types + noteType)

internal fun noteId(number: Int): String = UUID(0, number.toLong()).toString()

/**
 * One device of the two-device harness: the real engine, account and storage, with its own clock. Only sign-in, the
 * network and the server are fakes.
 */
internal class SyncDevice(
    folder: File,
    private val server: FakeSyncServer,
    var registry: SyncRegistry = SyncRegistry(),
    region: String = "da-DK",
    onQuery: ((String) -> Unit)? = null,
) : AutoCloseable {
    val clock = MutableClock()
    val fixture = AccountFixture(folder.apply { mkdirs() }, clock, region, onQuery)
    val store get() = SyncRowStore(fixture.database)

    var apis = SyncApiFactory { server.api(it) }

    private val context: Context = ApplicationProvider.getApplicationContext()

    fun engine() =
        SyncEngine(
            account = fixture.repository,
            apis = apis,
            database = fixture.database,
            registry = registry,
            store = store,
            localUser = fixture.localUser,
            clock = clock,
            idGenerator = IdGenerator { UUID.randomUUID().toString() },
            undoWindow = UndoWindow(context),
            scheduler = SyncScheduler(context),
            accountGone = fixture.goneHandler(),
            ioDispatcher = Dispatchers.IO,
        )

    suspend fun sync(): SyncOutcome = engine().run()

    /** The real status over this device, with a clock tick short enough for a test to wait for. */
    fun statuses(
        tick: kotlin.time.Duration = 20.milliseconds,
        firstFrame: FirstFrame = drawnFirstFrame(),
    ) = SyncStatusRepository(
        account = fixture.repository,
        database = fixture.database,
        store = store,
        registry = registry,
        network = fixture.network,
        scheduler = SyncScheduler(context),
        clock = clock,
        firstFrame = firstFrame,
        scope = fixture.scope,
        ioDispatcher = Dispatchers.IO,
        tick = tick,
    )

    /** Through the real sign-in; the account has no cloud data as far as "who am I" says. */
    suspend fun signIn(accountId: String = ACCOUNT_ID) {
        fixture.auth.account = account(accountId)
        fixture.me.answer = { meResponse(accountId) }
        fixture.repository.signIn(Activity())
        val state = fixture.repository.state.first { it is AccountState.SignedIn || it is AccountState.Deciding }
        if (state is AccountState.Deciding) {
            fixture.repository.useWithThisAccount()
            fixture.repository.state.first { it is AccountState.SignedIn }
        }
    }

    suspend fun signOutKeepingData() {
        fixture.repository.signOut(removeData = false)
        fixture.repository.state.first { it == AccountState.SignedOut }
    }

    /** Through the real sign-in to an account with cloud data, choosing "Use my cloud data". */
    suspend fun signInUsingCloudData() {
        fixture.me.answer = { meResponse(hasCloudData = true) }
        fixture.repository.signIn(Activity())
        fixture.repository.state.first { it is AccountState.Deciding }
        fixture.repository.useCloudData()
        fixture.repository.state.first { it is AccountState.SignedIn }
    }

    suspend fun name(): String? = fixture.userData().first?.displayName

    fun createNoteTable() {
        fixture.database.openHelper.writableDatabase.execSQL(
            "CREATE TABLE test_note (id TEXT NOT NULL PRIMARY KEY, created_at INTEGER NOT NULL, " +
                "updated_at INTEGER NOT NULL, deleted_at INTEGER, local_revision INTEGER NOT NULL, " +
                "synced_revision INTEGER NOT NULL DEFAULT 0, title TEXT NOT NULL, " +
                "title_changed_at INTEGER NOT NULL, pinned INTEGER NOT NULL, pinned_changed_at INTEGER NOT NULL)",
        )
    }

    fun addNote(
        number: Int,
        title: String,
    ) {
        val now = clock.millis()
        store.insert(
            noteType,
            LocalRow(
                id = noteId(number),
                createdAt = now,
                deletedAt = null,
                localRevision = 1,
                syncedRevision = 0,
                fields = mapOf("title" to SyncField(title, now), "pinned" to SyncField(false, now)),
            ),
        )
    }

    /** As seeded content: every device has it under the same id, with change time 0. */
    fun addDefaultNote(number: Int) {
        store.insert(
            noteType,
            LocalRow(
                id = noteId(number),
                createdAt = clock.millis(),
                deletedAt = null,
                localRevision = 1,
                syncedRevision = 0,
                fields = mapOf("title" to SyncField("Default $number", 0), "pinned" to SyncField(false, 0)),
            ),
        )
    }

    fun editNote(
        number: Int,
        title: String,
    ) = changeNote(number) { it.copy(fields = it.fields + ("title" to SyncField(title, clock.millis()))) }

    fun deleteNote(number: Int) = changeNote(number) { it.copy(deletedAt = clock.millis()) }

    /** Within the undo window: the deletion marker is cleared and nothing else changes. */
    fun undoDeleteNote(number: Int) = changeNote(number) { it.copy(deletedAt = null) }

    private fun changeNote(
        number: Int,
        change: (LocalRow) -> LocalRow,
    ) {
        val note = checkNotNull(note(number))
        store.update(noteType, change(note).copy(localRevision = note.localRevision + 1))
    }

    fun note(number: Int): LocalRow? = store.find(noteType, noteId(number))

    override fun close() = fixture.close()
}
