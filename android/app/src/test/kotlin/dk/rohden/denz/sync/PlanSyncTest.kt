package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.program.DeletedProgram
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.recovery.RecoveryInputsReader
import dk.rohden.denz.data.sync.SyncRegistry
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.Block
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.Phase
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.PlanSet
import dk.rohden.denz.domain.program.Program
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.program.SetKind
import dk.rohden.denz.domain.program.TargetField
import dk.rohden.denz.domain.recovery.RecoveryMode
import dk.rohden.denz.programs.ui.RecoveryEvaluator
import dk.rohden.denz.programs.ui.workingSets
import dk.rohden.denz.sync.data.afterBurstsOfChanges
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.MasterDataFixture
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.blockRow
import dk.rohden.denz.testing.later
import dk.rohden.denz.testing.setRow
import dk.rohden.denz.testing.syncAll
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private fun newId() = UUID.randomUUID().toString()

/** Programs on two devices, edited through the writer that the screens use. */
@RunWith(RobolectricTestRunner::class)
class PlanSyncTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val serverClock = MutableClock()
    private val server = FakeSyncServer(serverClock)
    private lateinit var phone: Planner
    private lateinit var tablet: Planner

    private class Planner(
        val device: SyncDevice,
    ) {
        private val database get() = device.fixture.database
        val writer by lazy {
            PlanWriter(database, device.fixture.queue, device.clock, IdGenerator { newId() })
        }
        private val repository by lazy {
            ProgramRepository(database, SyncedLibrary(device).exercises, Dispatchers.Default)
        }

        suspend fun create(name: String): String = checkNotNull(writer.createBlank(name).await())

        suspend fun write(
            programId: String,
            vararg edits: PlanEdit,
        ) = edits.forEach { assertThat(writer.write(programId, it).await(), name = it.toString()).isEqualTo(true) }

        suspend fun delete(programId: String): DeletedProgram = checkNotNull(writer.delete(programId).await())

        suspend fun tree(programId: String): Program? = repository.observeTree(programId).first()

        suspend fun names(): List<String> = repository.observeSummaries().first().map { it.name }
    }

    @Before
    fun open() {
        phone = Planner(SyncDevice(folder.root.resolve("phone"), server))
        tablet = Planner(SyncDevice(folder.root.resolve("tablet"), server))
    }

    @After
    fun close() {
        tablet.device.close()
        phone.device.close()
    }

    @Test
    fun aPlanNoteWithTwoLinesReachesTheOtherDevice() =
        runTest {
            val built = shared()
            val block =
                built.phases
                    .first()
                    .days
                    .first()
                    .sessions
                    .single()
                    .blocks
                    .single()
            later()

            tablet.write(built.id, PlanEdit.SetNotes(block.id, "Slow\nPause at the bottom"))
            sync(tablet, phone)

            val received =
                phone
                    .tree(built.id)
                    ?.phases
                    ?.first()
                    ?.days
                    ?.first()
                    ?.sessions
                    ?.single()
                    ?.blocks
                    ?.single()
            assertThat(received?.notes).isEqualTo("Slow\nPause at the bottom")
        }

    @Test
    fun aProgramBuiltOnTheTabletIsTheSameOnThePhoneUntilItIsDeleted() =
        runTest {
            signInBoth()
            val built = tablet.strength()
            assertThat(tablet.writer.start(built.id).await()).isEqualTo(true)
            sync(tablet, phone)

            val shown = checkNotNull(phone.tree(built.id))
            assertThat(shown).isEqualTo(tablet.tree(built.id))
            assertThat(shown.name).isEqualTo("Strength")
            assertThat(shown.lifecycle).isEqualTo(Lifecycle.Known.ACTIVE)
            assertThat(shown.phases.map { it.name }).containsExactly("Base", "Peak")
            assertThat(shown.phases.first().length).isEqualTo(PhaseLength.Repeat(4))
            assertThat(shown.phases.first().gapDays).isEqualTo(7)
            val session =
                shown.phases
                    .first()
                    .days
                    .first()
                    .sessions
                    .single()
            assertThat(session.name).isEqualTo("Push")
            assertThat(session.timeOfDayMinutes).isEqualTo(420)
            val block = session.blocks.single()
            assertThat(block.notes).isEqualTo("Slow")
            assertThat(block.sets.map { Triple(it.kind, it.reps, it.weightKg) }).containsExactly(
                Triple(SetKind.Known.WARMUP, 5, 20.0),
                Triple(SetKind.Known.WORKING, 8, 60.0),
                Triple(SetKind.Known.WORKING, 8, 60.0),
                Triple(SetKind.Known.WORKING, 8, 60.0),
            )

            later()
            tablet.delete(built.id)
            later()
            sync(tablet, phone)

            assertThat(phone.tree(built.id)).isNull()
            assertThat(phone.names()).isEmpty()
        }

    @Test
    fun aSyncedEditIsStillFlaggedAndCanStartWhenRefuseIsOn() =
        runTest {
            signInBoth()
            val phoneLibrary = SyncedLibrary(phone.device)
            val tabletLibrary = SyncedLibrary(tablet.device)
            phoneLibrary.seed()
            tabletLibrary.seed()
            phoneLibrary.await()
            tabletLibrary.await()

            val id = tablet.create("Recovery")
            sync(tablet, phone)
            phone.device.fixture.preferences
                .setRecoveryMode(RecoveryMode.REFUSE)
            phone.device.fixture.drain()
            sync(phone, tablet)

            val original = checkNotNull(tablet.tree(id))
            val phase = original.phases.single()
            val earlierSession =
                phase.days
                    .single()
                    .sessions
                    .single()
            val exerciseId = MasterDataFixture.exerciseId("chest_press")
            val firstBlock = Block(newId(), exerciseId, null, null, null, null, false, emptyList())
            val secondSession =
                Session(
                    newId(),
                    "Pull",
                    null,
                    listOf(Block(newId(), exerciseId, null, null, null, null, false, emptyList())),
                )
            val secondDay = Day(newId(), false, listOf(secondSession))
            tablet.write(
                id,
                PlanEdit.InsertBlock(earlierSession.id, firstBlock, 0),
                PlanEdit.InsertDay(phase.id, secondDay, phase.days.size),
            )
            sync(tablet, phone)

            val pulled = checkNotNull(phone.tree(id))
            val inputs = RecoveryInputsReader(phone.device.fixture.database, Dispatchers.Default).observe().first()
            assertThat(inputs.mode).isEqualTo(RecoveryMode.REFUSE)
            assertThat(RecoveryEvaluator().evaluate(pulled, inputs).conflicts.isNotEmpty()).isEqualTo(true)
            assertThat(phone.writer.start(id).await()).isEqualTo(true)

            val started = checkNotNull(phone.tree(id))
            assertThat(started.lifecycle).isEqualTo(Lifecycle.Known.ACTIVE)
            assertThat(RecoveryEvaluator().evaluate(started, inputs).conflicts.isNotEmpty()).isEqualTo(true)
        }

    @Test
    fun differentSetsAreBothKeptAndTheLaterEditOfOneFieldWins() =
        runTest {
            val built = shared()
            val block = built.pressBlock()
            val (first, second, third) = block.workingSets.map { it.id }

            later()
            phone.write(built.id, PlanEdit.SetTargets(block.id, TargetField.REPS, mapOf(first to 10.0, second to 5.0)))
            later()
            tablet.write(
                built.id,
                PlanEdit.SetTargets(block.id, TargetField.WEIGHT, mapOf(third to 70.0)),
                PlanEdit.SetTargets(block.id, TargetField.REPS, mapOf(second to 6.0)),
            )
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach { planner ->
                val sets = checkNotNull(planner.tree(built.id)).pressBlock().workingSets
                assertThat(sets.map { it.reps to it.weightKg }).containsExactly(10 to 60.0, 6 to 60.0, 8 to 70.0)
            }
        }

    @Test
    fun aDeletedPhaseWinsOverAnEditInsideItWhenTheDeleteSyncsFirst() = deletedPhase(deleteFirst = true)

    @Test
    fun aDeletedPhaseWinsOverAnEditInsideItWhenTheEditSyncsFirst() = deletedPhase(deleteFirst = false)

    @Test
    fun daysMovedOnBothDevicesEndInTheSameOrder() =
        runTest {
            val built = shared()
            val phase = built.phases.first()
            val (one, two, three) = phase.days.map { it.id }

            later()
            phone.write(built.id, PlanEdit.Reorder(phase.id, listOf(two, three, one)))
            later()
            tablet.write(built.id, PlanEdit.Reorder(phase.id, listOf(three, one, two)))
            sync(phone, tablet, phone)

            val order =
                checkNotNull(phone.tree(built.id))
                    .phases
                    .first()
                    .days
                    .map { it.id }
            assertThat(order.toSet()).isEqualTo(setOf(one, two, three))
            assertThat(
                checkNotNull(tablet.tree(built.id))
                    .phases
                    .first()
                    .days
                    .map { it.id },
            ).isEqualTo(order)
        }

    @Test
    fun aSetThatArrivesBeforeItsBlockIsShownOnlyWithTheBlock() =
        runTest {
            val built = shared()
            val session =
                built.phases
                    .first()
                    .days
                    .first()
                    .sessions
                    .single()
            val blockId = newId()
            val setId = newId()
            later()
            phone.device.fixture.database
                .planDao()
                .insertSets(listOf(setRow(setId, built.id, blockId)))
            sync(phone, tablet)

            assertThat(tablet.storedSet(setId)).isNotNull()
            assertThat(tablet.setIds(built.id).contains(setId)).isEqualTo(false)

            phone.device.fixture.database
                .planDao()
                .insertBlocks(listOf(blockRow(blockId, built.id, session.id, newId(), position = 1)))
            sync(phone, tablet)

            assertThat(tablet.setIds(built.id).contains(setId)).isEqualTo(true)
        }

    @Test
    fun whatIsDoneSignedOutStaysOnTheDeviceUntilTheNextSignIn() =
        runTest {
            val kept = phone.create("Kept")
            val dropped = phone.create("Dropped")
            phone.write(kept, PlanEdit.SetProgramName("Renamed"))
            phone.delete(dropped)
            later()
            phone.device.sync()

            assertThat(server.rows()).isEmpty()
            assertThat(phone.names()).containsExactly("Renamed")

            phone.device.signIn()
            tablet.device.signIn()
            later()
            sync(phone, tablet)

            assertThat(tablet.names()).containsExactly("Renamed")
            assertThat(tablet.tree(kept)).isEqualTo(phone.tree(kept))
            assertThat(tablet.tree(dropped)).isNull()
        }

    @Test
    fun aPlanEditSchedulesASync() {
        runBlocking {
            val programId = phone.create("Strength")
            val watching = CompletableDeferred<Unit>()
            val scheduled =
                async(Dispatchers.IO, CoroutineStart.UNDISPATCHED) {
                    phone.device.store
                        .dirtyRows(SyncRegistry().types)
                        .onEach { watching.complete(Unit) }
                        .afterBurstsOfChanges(50.milliseconds)
                        .first()
                }

            withTimeout(10.seconds) {
                watching.await()
                phone.write(programId, PlanEdit.SetProgramName("Power"))
                scheduled.await()
            }
        }
    }

    private fun deletedPhase(deleteFirst: Boolean) =
        runTest {
            val built = shared()
            val peak = built.phases.last()
            val session =
                peak.days
                    .single()
                    .sessions
                    .single()
            val block = session.blocks.single()
            val set = block.sets.single().id

            later()
            phone.write(built.id, PlanEdit.DeletePhase(peak.id))
            later()
            val added = press()
            tablet.write(
                built.id,
                PlanEdit.SetTargets(block.id, TargetField.REPS, mapOf(set to 2.0)),
                PlanEdit.InsertBlock(session.id, added, 1),
            )
            later()
            if (deleteFirst) sync(phone, tablet, phone) else sync(tablet, phone, tablet)

            listOf(phone, tablet).forEach { planner ->
                assertThat(checkNotNull(planner.tree(built.id)).phases.map { it.name }).containsExactly("Base")
                assertThat(planner.storedSet(set)?.deletedAt).isNotNull()
                assertThat(planner.setIds(built.id).intersect(added.sets.map { it.id }.toSet())).isEmpty()
            }
        }

    private suspend fun Planner.storedSet(id: String) =
        device.store.find(checkNotNull(SyncRegistry().find("program_set")), id)

    private suspend fun Planner.setIds(programId: String): Set<String> =
        checkNotNull(tree(programId))
            .phases
            .flatMap { it.days }
            .flatMap { it.sessions }
            .flatMap { it.blocks }
            .flatMap { it.sets }
            .mapTo(mutableSetOf()) { it.id }

    private fun Program.pressBlock(): Block =
        phases
            .first()
            .days
            .first()
            .sessions
            .single()
            .blocks
            .single()

    private fun set(
        kind: SetKind = SetKind.Known.WORKING,
        reps: Int = 8,
        weight: Double = 60.0,
    ) = PlanSet(newId(), kind, reps, weight, null, null, null, null)

    private fun press(vararg sets: PlanSet = arrayOf(set())): Block =
        Block(newId(), newId(), null, null, null, "Slow", false, sets.toList())

    private fun day(vararg sessions: Session) = Day(newId(), false, sessions.toList())

    /**
     * "Strength" with the phase "Base" of three days, the first with the session "Push" of one warm-up and three
     * working sets, and the phase "Peak" with one set.
     */
    private suspend fun Planner.strength(): Program {
        val id = create("Strength")
        val phase = checkNotNull(tree(id)).phases.single()
        val session =
            phase.days
                .single()
                .sessions
                .single()
        val block = press(set(SetKind.Known.WARMUP, 5, 20.0), set(), set(), set())
        val peak =
            Phase(
                newId(),
                "Peak",
                PhaseLength.Once,
                0,
                listOf(day(Session(newId(), "Max", null, listOf(press())))),
            )
        write(
            id,
            PlanEdit.SetPhaseName(phase.id, "Base"),
            PlanEdit.SetPhaseLength(phase.id, PhaseLength.Repeat(4)),
            PlanEdit.SetPhaseGap(phase.id, 7),
            PlanEdit.InsertDay(phase.id, day(Session(newId(), "Pull", null, emptyList())), 1),
            PlanEdit.InsertDay(phase.id, day(Session(newId(), "Legs", null, emptyList())), 2),
            PlanEdit.SetSessionName(session.id, "Push"),
            PlanEdit.SetSessionTime(session.id, 420),
            PlanEdit.InsertBlock(session.id, block, 0),
            PlanEdit.InsertPhase(peak, 1),
        )
        return checkNotNull(tree(id))
    }

    /** "Strength" built on the phone and then on both devices. */
    private suspend fun shared(): Program {
        signInBoth()
        val built = phone.strength()
        sync(phone, tablet)
        assertThat(tablet.tree(built.id)).isEqualTo(built)
        return built
    }

    private suspend fun signInBoth() {
        phone.device.signIn()
        tablet.device.signIn()
        sync(phone, tablet)
        later()
    }

    private fun later() = later(serverClock, phone.device, tablet.device)

    private suspend fun sync(vararg planners: Planner) = syncAll(*planners.map { it.device }.toTypedArray())
}
