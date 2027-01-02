package dk.rohden.denz.home.ui

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import dk.rohden.denz.domain.schedule.OccurrenceKey
import dk.rohden.denz.domain.schedule.SlotKey
import dk.rohden.denz.schedule.ui.MissedPromptModel
import dk.rohden.denz.testing.HOME_TODAY
import org.junit.Test

class HomeMissedPlacementTest {
    private val prompts = listOf(prompt("Endurance"), prompt("Strength"))

    @Test
    fun thePromptsSitOnTheFirstCardOfTodayThatIsStillToBeDone() {
        val cards =
            ScheduleCards(
                today =
                    listOf(
                        card("done", CardStatus.DONE),
                        card("skipped", CardStatus.SKIPPED),
                        card("elsewhere", CardStatus.IN_PROGRESS),
                        card("first"),
                        card("second"),
                    ),
                nextUp = card("next"),
                noActiveProgram = false,
            )

        val placed = HomeMapper.placeMissed(cards, prompts)

        assertThat(holders(placed)).containsExactly("first" to prompts)
        assertThat(placed.standaloneMissed).isEmpty()
    }

    @Test
    fun withNothingLeftTodayThePromptsSitOnTheNextUpCard() {
        val cards = ScheduleCards(listOf(card("done", CardStatus.DONE)), card("next"), noActiveProgram = false)

        val placed = HomeMapper.placeMissed(cards, prompts)

        assertThat(holders(placed)).containsExactly("next" to prompts)
        assertThat(placed.standaloneMissed).isEmpty()
    }

    @Test
    fun withoutACardToSitOnThePromptsStandOnTheirOwn() {
        val cards = ScheduleCards(listOf(card("done", CardStatus.DONE)), nextUp = null, noActiveProgram = false)

        val placed = HomeMapper.placeMissed(cards, prompts)

        assertThat(holders(placed)).isEmpty()
        assertThat(placed.standaloneMissed).containsExactly(*prompts.toTypedArray())
    }

    private fun holders(cards: ScheduleCards) =
        (cards.today + listOfNotNull(cards.nextUp))
            .filter { it.missedPrompts.isNotEmpty() }
            .map { it.key to it.missedPrompts }

    private fun prompt(program: String) = MissedPromptModel(program, program, 1, HOME_TODAY, null, emptyList())

    private fun card(
        name: String,
        status: CardStatus? = null,
    ) = WorkoutCardModel(
        key = name,
        occurrence = OccurrenceKey("run", SlotKey("phase", 0, "day"), name),
        sessionName = name,
        sessionNumber = 1,
        date = CardDate.Today,
        time = null,
        length = CardLength.Unknown,
        targets = null,
        position = CardPosition("Strength", null, 1, 1, 1, 1),
        action = null,
        status = status,
        logId = null,
        recoveryWarning = null,
    )
}
