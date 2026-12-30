package dk.rohden.denz.sync

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.ProgramRepository
import dk.rohden.denz.data.program.start
import dk.rohden.denz.data.schedule.DayTicker
import dk.rohden.denz.data.schedule.ScheduleRepository
import dk.rohden.denz.data.schedule.ScheduleResumeEvents
import dk.rohden.denz.data.schedule.ScheduleWriter
import dk.rohden.denz.data.schedule.ScheduleZoneProvider
import dk.rohden.denz.data.schedule.toDecisionOrNull
import dk.rohden.denz.di.IdGenerator
import dk.rohden.denz.domain.program.Day
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.schedule.Decision
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.ProgramRun
import dk.rohden.denz.domain.schedule.Projection
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleIntentPlan
import dk.rohden.denz.domain.schedule.ScheduleIntents
import dk.rohden.denz.domain.schedule.ScheduleInverse
import dk.rohden.denz.domain.schedule.ScheduleProjector
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.domain.units.WeightUnit
import dk.rohden.denz.testing.FakeSyncServer
import dk.rohden.denz.testing.FakeWorkoutLoggingBridge
import dk.rohden.denz.testing.MutableClock
import dk.rohden.denz.testing.SharingScopes
import dk.rohden.denz.testing.SyncDevice
import dk.rohden.denz.testing.SyncedLibrary
import dk.rohden.denz.testing.account
import dk.rohden.denz.testing.observeForRun
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** Shared storage, clocks and helpers for the focused two-device sync tests. */
internal abstract class TwoDeviceSyncFixture {
    private val sharing = SharingScopes()

    @get:Rule
    val folder = TemporaryFolder()

    protected val serverClock = MutableClock()
    protected val server = FakeSyncServer(serverClock)
    protected lateinit var phone: SyncDevice
    protected lateinit var tablet: SyncDevice

    @Before
    fun open() {
        phone = SyncDevice(folder.root.resolve("phone"), server)
        tablet = SyncDevice(folder.root.resolve("tablet"), server)
    }

    @After
    fun close() {
        sharing.close()
        tablet.close()
        phone.close()
    }

    protected fun differentFields(phoneFirst: Boolean) =
        runTest {
            signInBoth()
            later()
            phone.fixture.localUser.setDisplayName("Aron")
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)

            syncInOrder(phone, tablet, phoneFirst)

            listOf(phone, tablet).forEach {
                assertThat(it.name()).isEqualTo("Aron")
                assertThat(weightUnit(it)).isEqualTo(WeightUnit.LB)
            }
        }

    protected fun sameField(earlierFirst: Boolean) =
        runTest {
            signInBoth()
            later()
            // Both start from kg, so the phone's choice of lb and the tablet's back to kg are two edits.
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            sync(tablet, phone)
            phone.fixture.preferences.setWeightUnit(WeightUnit.KG)
            sync(phone, tablet)
            later()
            phone.fixture.preferences.setWeightUnit(WeightUnit.LB)
            tablet.clock.advance(Duration.ofMinutes(5))
            tablet.fixture.preferences.setWeightUnit(WeightUnit.LB)
            tablet.fixture.preferences.setWeightUnit(WeightUnit.KG)
            serverClock.advance(Duration.ofMinutes(5))

            syncInOrder(phone, tablet, earlierFirst)

            assertThat(weightUnit(phone)).isEqualTo(WeightUnit.KG)
            assertThat(weightUnit(tablet)).isEqualTo(WeightUnit.KG)
        }

    protected suspend fun syncInOrder(
        first: SyncDevice,
        second: SyncDevice,
        firstFirst: Boolean,
    ) {
        if (firstFirst) sync(first, second, first) else sync(second, first, second)
    }

    // Both link while untouched, so neither has anything to upload yet.
    protected suspend fun signInBoth() {
        phone.signIn()
        tablet.signIn()
        sync(phone, tablet)
    }

    protected fun later(duration: Duration = Duration.ofSeconds(10)) {
        listOf(phone.clock, tablet.clock, serverClock).forEach { it.advance(duration) }
    }

    protected suspend fun createScheduleDecision(
        device: SyncDevice,
        decisionId: String,
    ): String {
        val planWriter =
            PlanWriter(
                device.fixture.database,
                device.fixture.queue,
                device.clock,
                IdGenerator { UUID.randomUUID().toString() },
            )
        val programId = checkNotNull(planWriter.createBlank("Strength").await())
        val startDay = LocalDate.of(2026, 12, 25)
        assertThat(planWriter.start(programId, startDay).await()).isEqualTo(true)
        val run =
            device.fixture.database
                .programRunDao()
                .findLiveForProgram(programId)
                .single()
        val decision =
            Decision.SkipSession(
                id = decisionId,
                createdAt = device.clock.instant(),
                occurrence = OccurrenceKey(run.id, SlotKey("base", 0, "day"), "press"),
                decidedDay = startDay,
            )
        val plan = ScheduleIntentPlan(listOf(decision), ScheduleInverse(setOf(decisionId)))

        assertThat(
            ScheduleWriter(
                device.fixture.database,
                device.fixture.queue,
                device.clock,
                PlanWriter(
                    device.fixture.database,
                    device.fixture.queue,
                    device.clock,
                    IdGenerator { UUID.randomUUID().toString() },
                ),
            ).write(programId, run.id, plan)
                .await(),
        ).isEqualTo(true)
        return decisionId
    }

    protected suspend fun createScheduledProgram(
        device: SyncDevice,
        startDay: LocalDate,
    ): String {
        val writer = planWriter(device)
        val programId = checkNotNull(writer.createBlank("Strength").await())
        val program = checkNotNull(programRepository(device).observeTree(programId).first())
        val phase = program.phases.single()
        val push =
            phase.days
                .single()
                .sessions
                .single()
        val edit =
            PlanEdit.Batch(
                listOf(
                    PlanEdit.SetPhaseName(phase.id, "Base"),
                    PlanEdit.SetSessionName(push.id, "Push"),
                    PlanEdit.InsertDay(
                        phase.id,
                        Day("pull-day", false, listOf(Session("pull", "Pull", null, emptyList()))),
                        1,
                    ),
                    PlanEdit.InsertDay(
                        phase.id,
                        Day("legs-day", false, listOf(Session("legs", "Legs", null, emptyList()))),
                        2,
                    ),
                ),
            )
        assertThat(writer.write(programId, edit).await()).isEqualTo(true)
        val deviceToday = today(device)
        val storedStartDay = startDay.coerceAtLeast(deviceToday)
        assertThat(writer.start(programId, storedStartDay).await()).isEqualTo(true)
        if (storedStartDay != startDay) {
            backdatePlanDays(device, programId, startDay)
            backdateRun(device, programId, startDay)
        }
        return programId
    }

    private suspend fun backdatePlanDays(
        device: SyncDevice,
        programId: String,
        createdAtDay: LocalDate,
    ) {
        val dao = device.fixture.database.planDao()
        val days =
            dao.findDaysIncludingDeleted(programId).map { day ->
                day.copy(createdAt = createdAtDay.atStartOfDay(ZoneOffset.UTC).toInstant())
            }
        dao.update(emptyList(), days, emptyList(), emptyList(), emptyList())
    }

    private suspend fun backdateRun(
        device: SyncDevice,
        programId: String,
        startDay: LocalDate,
    ) {
        val dao = device.fixture.database.programRunDao()
        val run = dao.findLiveForProgram(programId).single()
        val now = device.clock.instant()
        dao.update(
            run.copy(
                updatedAt = now,
                localRevision = run.localRevision + 1,
                startDay = startDay.toEpochDay(),
                startDayChangedAt = now,
            ),
        )
    }

    protected suspend fun writeIntent(
        device: SyncDevice,
        projection: Projection,
        intent: ScheduleIntent,
        today: LocalDate,
    ): ScheduleIntentPlan {
        val plan =
            checkNotNull(
                ScheduleIntents.plan(
                    projection,
                    intent,
                    today,
                    device.clock.instant(),
                    newId = { UUID.randomUUID().toString() },
                ),
            )
        assertThat(
            ScheduleWriter(device.fixture.database, device.fixture.queue, device.clock, planWriter(device))
                .write(projection.programId, projection.run.id, plan)
                .await(),
        ).isEqualTo(true)
        return plan
    }

    protected suspend fun projection(
        device: SyncDevice,
        programId: String,
        today: LocalDate,
        performed: List<Performed> = emptyList(),
    ): Projection {
        val runRow =
            device.fixture.database
                .programRunDao()
                .findLiveForProgram(programId)
                .single()
        val run = ProgramRun(runRow.id, runRow.programId, runRow.createdAt, LocalDate.ofEpochDay(runRow.startDay))
        val skeleton = checkNotNull(programRepository(device).observeSkeleton(programId).first())
        val decisions =
            device.fixture.database
                .scheduleDecisionDao()
                .observeForRun(
                    run.id,
                ).first()
                .mapNotNull { it.toDecisionOrNull() }
        return ScheduleProjector.project(
            skeleton,
            run,
            today,
            today.plusDays(400),
            ZoneOffset.UTC,
            decisions,
            performed,
        )
    }

    protected fun performed(
        session: dk.rohden.denz.domain.schedule.ProjectionEntry.Session,
        date: LocalDate,
    ) = Performed(
        occurrence = session.occurrence,
        programId = session.programId,
        logId = "performed-${session.sessionId}",
        startedAt = date.atTime(8, 0).atOffset(ZoneOffset.UTC).toInstant(),
        zoneId = ZoneOffset.UTC.id,
        state = PerformedState.COMPLETED,
        displayName = session.name.orEmpty(),
        programName = session.programName,
    )

    protected fun planWriter(device: SyncDevice) =
        PlanWriter(
            device.fixture.database,
            device.fixture.queue,
            device.clock,
            IdGenerator { UUID.randomUUID().toString() },
        )

    protected fun programRepository(device: SyncDevice) =
        ProgramRepository(device.fixture.database, SyncedLibrary(device).exercises, Dispatchers.Default)

    protected fun scheduleRepository(
        device: SyncDevice,
        workoutLogging: FakeWorkoutLoggingBridge,
    ) = ScheduleRepository(
        database = device.fixture.database,
        programs = programRepository(device),
        ticker =
            DayTicker(
                ApplicationProvider.getApplicationContext(),
                device.clock,
                Dispatchers.Default,
                ScheduleZoneProvider { ZoneOffset.UTC },
                ScheduleResumeEvents { {} },
            ),
        workoutLogging = workoutLogging,
        dispatcher = Dispatchers.Default,
        calculateProjection =
            { skeleton, run, currentDay, horizon, zone, decisions, performed ->
                ScheduleProjector.project(skeleton, run, currentDay, horizon, zone, decisions, performed)
            },
        sharingScope = sharing.create(),
    )

    protected fun today(device: SyncDevice) =
        device.clock
            .instant()
            .atZone(ZoneOffset.UTC)
            .toLocalDate()

    protected suspend fun sync(vararg devices: SyncDevice) {
        devices.forEach { assertThat(it.sync()).isEqualTo(dk.rohden.denz.sync.data.SyncOutcome.SUCCESS) }
    }

    protected suspend fun weightUnit(device: SyncDevice): WeightUnit? =
        device.fixture
            .userData()
            .second
            ?.weightUnit
}
