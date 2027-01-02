package dk.rohden.denz.home.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.domain.program.Session
import dk.rohden.denz.domain.schedule.Performed
import dk.rohden.denz.domain.schedule.PerformedState
import dk.rohden.denz.domain.schedule.SessionPosition
import dk.rohden.denz.domain.schedule.SessionStatus
import dk.rohden.denz.testing.HOME_TODAY
import dk.rohden.denz.testing.emptyPlan
import dk.rohden.denz.testing.homeSchedule
import dk.rohden.denz.testing.performedWorkout
import dk.rohden.denz.testing.plannedPlan
import dk.rohden.denz.testing.projectedSession
import org.junit.Test
import java.util.Locale

private val US = HomeFormats(Locale.US, "EEE, MMM d, y", "h:mm a")
private val DANISH = HomeFormats(Locale.forLanguageTag("da-DK"), "EEE d. MMM y", "HH.mm")

class HomeCardMapperTest {
    private val tomorrow = HOME_TODAY.plusDays(1)

    @Test
    fun sessionsFromTwoProgramsShowTheTimedOneFirst() {
        val upper = projectedSession("Upper", program = "Strength")
        val run = projectedSession("Run", program = "Endurance", timeOfDayMinutes = 7 * 60)

        val (today) = cards(homeSchedule(upper, run))

        assertThat(today.map { it.sessionName }).containsExactly("Run", "Upper")
    }

    @Test
    fun twoSessionsOfOneProgramOnOneDayAreOrderedByTime() {
        val lift = projectedSession("Lift", timeOfDayMinutes = 18 * 60 + 30, planOrder = 0)
        val mobility = projectedSession("Mobility", timeOfDayMinutes = 7 * 60, planOrder = 1)

        val (today) = cards(homeSchedule(lift, mobility))

        assertThat(today.map { it.sessionName }).containsExactly("Mobility", "Lift")
    }

    @Test
    fun theLiveSessionGetsNoTodayCard() {
        val pull = projectedSession("Pull", status = SessionStatus.DONE)
        val legs = projectedSession("Legs", planOrder = 1)

        val (today) =
            cards(
                homeSchedule(pull, legs),
                listOf(performedWorkout(pull, PerformedState.STARTED, logId = "live")),
                liveWorkoutId = "live",
            )

        assertThat(today.map { it.sessionName }).containsExactly("Legs")
        assertThat(today.single().action).isNull()
    }

    @Test
    fun aSessionDoneTodayIsMarkedDoneWithoutAStartAndOpensItsLog() {
        val pull = projectedSession("Pull", status = SessionStatus.DONE)

        listOf(PerformedState.COMPLETED, PerformedState.AUTO_FINISHED).forEach { state ->
            val card = cards(homeSchedule(pull), listOf(performedWorkout(pull, state))).first.single()

            assertThat(card.status).isEqualTo(CardStatus.DONE)
            assertThat(card.action).isNull()
            assertThat(card.logId).isEqualTo("log-Pull")
        }
    }

    @Test
    fun aSessionSkippedTodayIsMarkedSkippedWithoutAStartAndOpensItsPreview() {
        val card = cards(homeSchedule(projectedSession("Pull", status = SessionStatus.SKIPPED))).first.single()

        assertThat(card.status).isEqualTo(CardStatus.SKIPPED)
        assertThat(card.action).isNull()
        assertThat(card.logId).isNull()
    }

    @Test
    fun aSessionRunningOnAnotherInstallIsInProgressWithoutAStartAndOpensItsLog() {
        val pull = projectedSession("Pull", status = SessionStatus.DONE)

        val card = cards(homeSchedule(pull), listOf(performedWorkout(pull, PerformedState.STARTED))).first.single()

        assertThat(card.status).isEqualTo(CardStatus.IN_PROGRESS)
        assertThat(card.action).isNull()
        assertThat(card.logId).isEqualTo("log-Pull")
    }

    @Test
    fun onARestDayThereIsOnlyTheNextUpCard() {
        val (today, nextUp) = cards(homeSchedule(projectedSession("Legs", tomorrow)))

        assertThat(today).isEmpty()
        assertThat(nextUp?.sessionName).isEqualTo("Legs")
        assertThat(nextUp?.action).isEqualTo(CardAction.START_EARLY)
        assertThat(nextUp?.date).isEqualTo(CardDate.Tomorrow)
    }

    @Test
    fun onlyTheFirstSessionAfterTodayIsNextUp() {
        val legs = projectedSession("Legs", tomorrow, program = "Strength")
        val run = projectedSession("Run", tomorrow.plusDays(1), program = "Endurance", timeOfDayMinutes = 7 * 60)

        val (_, nextUp) = cards(homeSchedule(run, legs))

        assertThat(nextUp?.sessionName).isEqualTo("Legs")
    }

    @Test
    fun twoSessionsOnTheNextDateAreOrderedLikeTodaysCards() {
        val lift = projectedSession("Lift", tomorrow, program = "Strength", timeOfDayMinutes = 18 * 60 + 30)
        val run = projectedSession("Run", tomorrow, program = "Endurance", timeOfDayMinutes = 7 * 60)

        val (_, nextUp) = cards(homeSchedule(lift, run))

        assertThat(nextUp?.sessionName).isEqualTo("Run")
    }

    @Test
    fun withNothingPlannedAfterTodayThereIsNoNextUpCard() {
        val done = projectedSession("Early", tomorrow, status = SessionStatus.DONE)

        val (_, nextUp) = cards(homeSchedule(projectedSession("Pull"), done))

        assertThat(nextUp).isNull()
    }

    @Test
    fun aCardOfAProgramWithSeveralPhasesNamesThePhaseAndItsPlaceInEnglish() {
        val push =
            projectedSession(
                "Push",
                tomorrow,
                timeOfDayMinutes = 18 * 60,
                position = SessionPosition("Strength", "hypertrophy", "Hypertrophy", 2, 3, 0, 3, 7),
            )

        val card = checkNotNull(cards(homeSchedule(push), sessions = mapOf("Push" to plannedPlan("Push", 45))).second)

        assertThat(card.sessionName).isEqualTo("Push")
        assertThat(card.date).isEqualTo(CardDate.Tomorrow)
        assertThat(card.time).isEqualTo("6:00 PM")
        assertThat(card.length).isEqualTo(CardLength.Minutes(45))
        assertThat(card.position).isEqualTo(CardPosition("Strength", "Hypertrophy", 2, 3, 3, 7))
    }

    @Test
    fun aCardOfASinglePhaseProgramShowsTheWeekdayAndNoPhaseName() {
        val a =
            projectedSession(
                "A",
                HOME_TODAY.plusDays(5),
                program = "Full body",
                position = SessionPosition("Full body", "base", "Base", 1, 1, 0, 1, 3),
            )

        val card = checkNotNull(cards(homeSchedule(a)).second)

        assertThat(card.date).isEqualTo(CardDate.On("Thu, Jan 7, 2027"))
        assertThat(card.time).isNull()
        assertThat(card.position).isEqualTo(CardPosition("Full body", null, 1, 1, 1, 3))
    }

    @Test
    fun aDanishCardShowsItsDateAndTimeInDanish() {
        val legs = projectedSession("Legs", HOME_TODAY.plusDays(4), timeOfDayMinutes = 18 * 60)

        val card = checkNotNull(cards(homeSchedule(legs), formats = DANISH).second)

        assertThat(card.date).isEqualTo(CardDate.On("ons. 6. jan. 2027"))
        assertThat(card.time).isEqualTo("18.00")
    }

    @Test
    fun theLengthFollowsTheCurrentPlanAndSaysWhenThereIsNoExercise() {
        val push = homeSchedule(projectedSession("Push"))

        fun length(plan: Session?) =
            cards(push, sessions = plan?.let { mapOf("Push" to it) }.orEmpty()).first.single().length

        assertThat(length(null)).isEqualTo(CardLength.Unknown)
        assertThat(length(emptyPlan("Push"))).isEqualTo(CardLength.NoExercises)
        assertThat(length(plannedPlan("Push", 45))).isEqualTo(CardLength.Minutes(45))
        assertThat(length(plannedPlan("Push", 52))).isEqualTo(CardLength.Minutes(52))
    }

    @Test
    fun whileAWorkoutIsLiveNoCardOffersAStart() {
        val schedule = homeSchedule(projectedSession("Pull"), projectedSession("Legs", tomorrow))

        val (today, nextUp) = cards(schedule, liveWorkoutId = "quick")

        assertThat(today.single().action).isNull()
        assertThat(nextUp?.action).isNull()
    }

    @Test
    fun onTheNextDayYesterdaysSessionIsGoneAndTheNewDaysIsTodays() {
        val pull = projectedSession("Pull", status = SessionStatus.MISSED)
        val legs = projectedSession("Legs", tomorrow, status = SessionStatus.TODAY)

        val (today, nextUp) = cards(homeSchedule(pull, legs, today = tomorrow))

        assertThat(today.map { it.sessionName }).containsExactly("Legs")
        assertThat(today.single().date).isEqualTo(CardDate.Today)
        assertThat(nextUp).isNull()
    }

    private fun cards(
        snapshot: ScheduleSnapshot,
        performed: List<Performed> = emptyList(),
        liveWorkoutId: String? = null,
        sessions: Map<String, Session?> = emptyMap(),
        formats: HomeFormats = US,
    ) = HomeMapper.workoutCards(
        cards = HomeMapper.cardSessions(snapshot, performed, liveWorkoutId),
        today = snapshot.today.date,
        performed = performed,
        live = liveWorkoutId != null,
        sessions = sessions,
        warnings = emptyMap(),
        formats = formats,
    )
}
