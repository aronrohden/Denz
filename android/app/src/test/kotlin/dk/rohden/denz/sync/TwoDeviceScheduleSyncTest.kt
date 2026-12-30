package dk.rohden.denz.sync

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import dk.rohden.denz.data.program.PlanWriter
import dk.rohden.denz.data.program.start
import dk.rohden.denz.domain.program.Lifecycle
import dk.rohden.denz.domain.program.PhaseLength
import dk.rohden.denz.domain.program.PlanEdit
import dk.rohden.denz.domain.schedule.ScheduleIntent
import dk.rohden.denz.domain.schedule.ScheduleScope
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.sync.data.SyncOutcome
import dk.rohden.denz.testing.account
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.IOException
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** Schedule decisions and active-run state replicated between devices. */
@RunWith(RobolectricTestRunner::class)
internal class TwoDeviceScheduleSyncTest : TwoDeviceSyncFixture() {
    @Test
    fun aNewlyRegisteredProgramRunSyncsItsChosenStartDateToAnotherDevice() =
        runTest {
            signInBoth()
            val writer =
                PlanWriter(phone.fixture.database, phone.fixture.queue, phone.clock, { UUID.randomUUID().toString() })
            val programId = checkNotNull(writer.createBlank("Strength").await())
            val startDay = LocalDate.of(2026, 12, 25)
            assertThat(writer.start(programId, startDay).await()).isEqualTo(true)

            sync(phone, tablet)

            val phoneRun =
                phone.fixture.database
                    .programRunDao()
                    .findLiveForProgram(programId)
                    .single()
            val tabletRun =
                tablet.fixture.database
                    .programRunDao()
                    .findLiveForProgram(programId)
                    .single()
            assertThat(tabletRun.id to tabletRun.startDay).isEqualTo(phoneRun.id to startDay.toEpochDay())
            assertThat(server.row("program_run", phoneRun.id)).isNotNull()
        }

    @Test
    fun aScheduleDecisionSyncsFromOneDeviceToAnother() =
        runTest {
            signInBoth()
            val decisionId = createScheduleDecision(phone, "skip-from-phone")

            sync(phone, tablet)

            val tabletDecision =
                checkNotNull(
                    tablet.fixture.database
                        .scheduleDecisionDao()
                        .findByIdIncludingDeleted(decisionId),
                )
            assertThat(tabletDecision.kind).isEqualTo("skip_session")
            assertThat(server.row("schedule_decision", decisionId)).isNotNull()
        }

    @Test
    fun pushingOnThePhoneMovesTheTabletProjectionAndItsLaterSessions() =
        runTest {
            signInBoth()
            val today = today(phone)
            val programId = createScheduledProgram(phone, today)
            sync(phone, tablet)
            val original = projection(phone, programId, today)
            assertThat(original.sessions.map { it.name to it.date })
                .isEqualTo(listOf("Push" to today, "Pull" to today.plusDays(1), "Legs" to today.plusDays(2)))

            val push = original.sessions.single { it.name == "Push" }
            val plan = writeIntent(phone, original, ScheduleIntent.Push(push.occurrence, ScheduleScope.SESSION), today)
            sync(phone, tablet)

            val received = projection(tablet, programId, today)
            assertThat(received.sessions.map { it.name to it.date })
                .isEqualTo(
                    listOf(
                        "Push" to today.plusDays(1),
                        "Pull" to today.plusDays(2),
                        "Legs" to today.plusDays(3),
                    ),
                )
            assertThat(received.sessions.single { it.name == "Push" }.status).isEqualTo(SessionStatus.PLANNED)
            assertThat(server.row("schedule_decision", plan.decisions.single().id)).isNotNull()
        }

    @Test
    fun anOfflinePushAndLaterSkipConvergeOnBothDevices() =
        runTest {
            signInBoth()
            val today = today(phone)
            val startDay = today.minusDays(2)
            val programId = createScheduledProgram(phone, startDay)
            sync(phone, tablet)

            val initial = projection(phone, programId, today)
            assertThat(initial.sessions.map { it.name }).isEqualTo(listOf("Push", "Pull", "Legs"))
            val pushSession = initial.sessions.single { it.name == "Push" }
            val performed = performed(pushSession, startDay)
            val phoneBefore = projection(phone, programId, today, listOf(performed))
            val tabletBefore = projection(tablet, programId, today, listOf(performed))
            assertThat(phoneBefore.sessions.map { it.name }).isEqualTo(listOf("Push", "Pull", "Legs"))
            assertThat(tabletBefore.sessions.map { it.name }).isEqualTo(listOf("Push", "Pull", "Legs"))
            val missed = phoneBefore.sessions.single { it.name == "Pull" }
            assertThat(missed.date).isEqualTo(today.minusDays(1))
            assertThat(missed.status).isEqualTo(SessionStatus.MISSED)
            assertThat(tabletBefore.sessions.single { it.name == "Pull" }.status).isEqualTo(SessionStatus.MISSED)

            phone.fixture.online = false
            tablet.fixture.online = false
            phone.clock.now = today.atTime(8, 0).atOffset(ZoneOffset.UTC).toInstant()
            tablet.clock.now = today.atTime(9, 0).atOffset(ZoneOffset.UTC).toInstant()
            server.before = { throw IOException("offline") }
            val pushPlan =
                writeIntent(phone, phoneBefore, ScheduleIntent.Push(missed.occurrence, ScheduleScope.SESSION), today)
            val skipPlan =
                writeIntent(tablet, tabletBefore, ScheduleIntent.Skip(missed.occurrence, ScheduleScope.SESSION), today)
            assertThat(server.row("schedule_decision", pushPlan.decisions.single().id)).isNull()
            assertThat(server.row("schedule_decision", skipPlan.decisions.single().id)).isNull()

            server.before = {}
            phone.fixture.online = true
            tablet.fixture.online = true
            sync(phone, tablet, phone, tablet)

            listOf(phone, tablet).forEach { device ->
                val converged = projection(device, programId, today, listOf(performed))
                val resolved = converged.sessions.single { it.name == "Pull" }
                assertThat(resolved.date).isEqualTo(today.minusDays(1))
                assertThat(resolved.status).isEqualTo(SessionStatus.SKIPPED)
                assertThat(converged.sessions.single { it.name == "Legs" }.date).isEqualTo(today)
                val storedSkip =
                    device.fixture.database
                        .scheduleDecisionDao()
                        .findByIdIncludingDeleted(skipPlan.decisions.single().id)
                assertThat(storedSkip?.targetDay).isEqualTo(today.minusDays(1).toEpochDay())
            }
            assertThat(server.row("schedule_decision", pushPlan.decisions.single().id)).isNotNull()
            assertThat(server.row("schedule_decision", skipPlan.decisions.single().id)).isNotNull()
        }

    @Test
    fun startingOnTheTabletSyncsTheStartDateAndProjectedSessionsToThePhone() =
        runTest {
            signInBoth()
            val startDay = today(tablet).plusDays(1)
            val programId = createScheduledProgram(tablet, startDay)

            sync(tablet, phone)

            val phoneRun =
                phone.fixture.database
                    .programRunDao()
                    .findLiveForProgram(programId)
                    .single()
            assertThat(phoneRun.startDay).isEqualTo(startDay.toEpochDay())
            val phoneProgram = programRepository(phone).observeTree(programId).first()
            assertThat(phoneProgram?.lifecycle).isEqualTo(Lifecycle.Known.ACTIVE)
            assertThat(projection(phone, programId, today(phone)).sessions.map { it.name to it.date })
                .isEqualTo(
                    listOf(
                        "Push" to startDay,
                        "Pull" to startDay.plusDays(1),
                        "Legs" to startDay.plusDays(2),
                    ),
                )
        }

    @Test
    fun anOfflineScheduleDecisionSurvivesRestartAndUploadsWhenSyncRecovers() =
        runTest {
            phone.signIn()
            sync(phone)
            val decisionId = createScheduleDecision(phone, "skip-after-restart")
            server.before = { throw IOException("offline") }

            assertThat(phone.sync()).isEqualTo(SyncOutcome.RETRY)
            assertThat(server.row("schedule_decision", decisionId)).isNull()
            assertThat(
                phone.fixture.database
                    .scheduleDecisionDao()
                    .findByIdIncludingDeleted(decisionId)
                    ?.syncedRevision,
            ).isEqualTo(0L)

            server.before = {}
            phone.fixture.restart()
            phone.fixture.auth.cached = account()

            assertThat(phone.sync()).isEqualTo(SyncOutcome.SUCCESS)

            val stored =
                checkNotNull(
                    phone.fixture.database
                        .scheduleDecisionDao()
                        .findByIdIncludingDeleted(decisionId),
                )
            assertThat(stored.syncedRevision).isEqualTo(stored.localRevision)
            assertThat(server.row("schedule_decision", decisionId)).isNotNull()
        }

    @Test(timeout = 60_000)
    fun devicesThatEachDeleteTheOtherDayOfAForeverPhaseStillGetASchedule() =
        runTest {
            signInBoth()
            val today = today(phone)
            val programId = createScheduledProgram(phone, today)
            val phase = checkNotNull(programRepository(phone).observeTree(programId).first()).phases.single()
            val (push, pull, legs) = phase.days.map { it.id }
            val twoForeverDays =
                PlanEdit.Batch(
                    listOf(PlanEdit.DeleteDay(legs), PlanEdit.SetPhaseLength(phase.id, PhaseLength.Forever)),
                )
            assertThat(planWriter(phone).write(programId, twoForeverDays).await()).isEqualTo(true)
            sync(phone, tablet)

            later()
            assertThat(planWriter(phone).write(programId, PlanEdit.DeleteDay(push)).await()).isEqualTo(true)
            assertThat(planWriter(tablet).write(programId, PlanEdit.DeleteDay(pull)).await()).isEqualTo(true)
            // A deletion is uploaded once it can no longer be undone.
            later(Duration.ofMinutes(1))
            sync(phone, tablet, phone)

            listOf(phone, tablet).forEach { device ->
                val merged = checkNotNull(programRepository(device).observeSkeleton(programId).first())
                assertThat(merged.phases.single().days).isEqualTo(emptyList())
                assertThat(projection(device, programId, today).entries).isEqualTo(emptyList())
            }
        }

    @Test
    fun anUnknownDecisionKindArrivesUnchangedAndChangesNothing() =
        runTest {
            signInBoth()
            val today = today(phone)
            val programId = createScheduledProgram(phone, today)
            sync(phone, tablet)
            val before = projection(tablet, programId, today)
            val initial = projection(phone, programId, today)
            val written =
                writeIntent(
                    phone,
                    initial,
                    ScheduleIntent.Skip(initial.sessions.first().occurrence, ScheduleScope.SESSION),
                    today,
                )
            val dao = phone.fixture.database.scheduleDecisionDao()
            val known = checkNotNull(dao.findByIdIncludingDeleted(written.decisions.single().id))
            dao.update(known.copy(kind = "from_a_later_version", localRevision = known.localRevision + 1))

            sync(phone, tablet)

            val arrived =
                checkNotNull(
                    tablet.fixture.database
                        .scheduleDecisionDao()
                        .findByIdIncludingDeleted(known.id),
                )
            assertThat(arrived.kind).isEqualTo("from_a_later_version")
            assertThat(arrived.targetDay).isEqualTo(known.targetDay)
            assertThat(arrived.sessionId).isEqualTo(known.sessionId)
            assertThat(projection(tablet, programId, today)).isEqualTo(before)
        }

    @Test
    fun anOfflinePickUpTheSlackSurvivesRestartAndReachesTheOtherDevice() =
        runTest {
            signInBoth()
            val today = today(phone)
            val startDay = today.minusDays(2)
            val programId = createScheduledProgram(phone, startDay)
            sync(phone, tablet)
            server.before = { throw IOException("offline") }
            // Training once makes the day after it missed.
            val trained = listOf(performed(projection(phone, programId, today).sessions.first(), startDay))
            val before = projection(phone, programId, today, trained)
            val plan = writeIntent(phone, before, ScheduleIntent.PickUpTheSlack, today)
            val pickedUp = projection(phone, programId, today, trained).sessions.map { it.name to it.date }
            assertThat(pickedUp).isNotEqualTo(before.sessions.map { it.name to it.date })
            assertThat(phone.sync()).isEqualTo(SyncOutcome.RETRY)

            server.before = {}
            phone.fixture.restart()
            phone.fixture.auth.cached = account()

            assertThat(projection(phone, programId, today, trained).sessions.map { it.name to it.date })
                .isEqualTo(pickedUp)
            sync(phone, tablet)
            plan.decisions.forEach { assertThat(server.row("schedule_decision", it.id)).isNotNull() }
            assertThat(projection(tablet, programId, today, trained).sessions.map { it.name to it.date })
                .isEqualTo(pickedUp)
        }
}
