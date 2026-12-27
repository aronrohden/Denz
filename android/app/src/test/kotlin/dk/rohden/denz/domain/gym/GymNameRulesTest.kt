package dk.rohden.denz.domain.gym

import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.domain.exercise.NameError
import dk.rohden.denz.domain.exercise.NameResult
import org.junit.Test

class GymNameRulesTest {
    private fun errorOf(
        input: String,
        vararg others: String,
    ) = (validateGymName(input, others.toList()) as? NameResult.Invalid)?.error

    @Test
    fun aNameIsTrimmed() {
        assertThat(validateGymName("  Home  ", emptyList())).isEqualTo(NameResult.Valid("Home"))
    }

    @Test
    fun onlySpacesIsEmpty() {
        assertThat(errorOf("   ")).isEqualTo(NameError.EMPTY)
    }

    @Test
    fun fortyCharactersFitAndFortyOneDoNot() {
        assertThat(errorOf("a".repeat(40))).isEqualTo(null)
        assertThat(errorOf("a".repeat(41))).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun anEmojiCountsAsOneCharacter() {
        assertThat(errorOf("\uD83C\uDFCB".repeat(40))).isEqualTo(null)
        assertThat(errorOf("\uD83C\uDFCB".repeat(41))).isEqualTo(NameError.TOO_LONG)
    }

    @Test
    fun lineBreaksAndControlCharactersAreRefused() {
        listOf("Ho\nme", "Home\n", "Ho\tme", "Ho\u0000me", "Ho\u2028me").forEach {
            assertThat(errorOf(it)).isEqualTo(NameError.INVALID_CHARACTERS)
        }
    }

    @Test
    fun aNameOfAnotherGymIsRefusedIgnoringCase() {
        assertThat(errorOf("HOME", "Home")).isEqualTo(NameError.DUPLICATE)
        assertThat(errorOf(" home ", "Home")).isEqualTo(NameError.DUPLICATE)
        assertThat(errorOf("Home 2", "Home")).isEqualTo(null)
    }
}
