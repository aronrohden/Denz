package dk.rohden.denz.data.user

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class DisplayNameTest {
    @Test
    fun aNameIsAccepted() {
        assertThat(validateDisplayName("Aron")).isEqualTo(DisplayNameResult.Accepted("Aron"))
    }

    @Test
    fun surroundingWhitespaceIsTrimmed() {
        assertThat(validateDisplayName("  Aron  ")).isEqualTo(DisplayNameResult.Accepted("Aron"))
        assertThat(validateDisplayName("\u00A0Aron\u2003")).isEqualTo(DisplayNameResult.Accepted("Aron"))
    }

    @Test
    fun innerWhitespaceIsKept() {
        assertThat(validateDisplayName("Aron  Rohden")).isEqualTo(DisplayNameResult.Accepted("Aron  Rohden"))
    }

    @Test
    fun anEmptyOrWhitespaceOnlyNameMeansNoName() {
        assertThat(validateDisplayName("")).isEqualTo(DisplayNameResult.Accepted(null))
        assertThat(validateDisplayName("     ")).isEqualTo(DisplayNameResult.Accepted(null))
    }

    @Test
    fun fortyCodePointsAreAcceptedAndFortyOneAreRejected() {
        assertThat(validateDisplayName("a".repeat(40))).isEqualTo(DisplayNameResult.Accepted("a".repeat(40)))
        assertThat(validateDisplayName("a".repeat(41)))
            .isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.TOO_LONG))
    }

    @Test
    fun fortyAstralEmojiFitTheLimitEvenThoughTheyTakeEightyUtf16Units() {
        val fortyEmoji = "💪".repeat(40)

        assertThat(fortyEmoji.length).isEqualTo(80)
        assertThat(validateDisplayName(fortyEmoji)).isEqualTo(DisplayNameResult.Accepted(fortyEmoji))
        assertThat(validateDisplayName("💪".repeat(41)))
            .isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.TOO_LONG))
    }

    @Test
    fun theLimitCountsTheTrimmedName() {
        val padded = "  ${"a".repeat(40)}  "

        assertThat(validateDisplayName(padded)).isEqualTo(DisplayNameResult.Accepted("a".repeat(40)))
        assertThat(displayNameLength(padded)).isEqualTo(40)
    }

    @Test
    fun nonLatinLettersAndEmojiAreKeptUnchanged() {
        listOf("Søren 💪", "Åse", "李小龍", "Αλέξανδρος", "Zoë").forEach { name ->
            assertThat(validateDisplayName(name), name = name).isEqualTo(DisplayNameResult.Accepted(name))
        }
    }

    @Test
    fun lineBreaksAreRejectedEvenAtTheEdges() {
        listOf("Aron\nRohden", "Aron\r\nRohden", "Aron\n", "\nAron", "Aron\u0085", "Aron\u2028", "Aron\u2029")
            .forEach { input ->
                assertThat(validateDisplayName(input), name = input.encode())
                    .isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.LINE_BREAK))
            }
    }

    @Test
    fun otherControlCharactersAreRejected() {
        listOf("Aron\u0000", "Aron\u0007", "Aron\tRohden", "\u001BAron", "Aron\u007F").forEach { input ->
            assertThat(validateDisplayName(input), name = input.encode())
                .isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.CONTROL_CHARACTER))
        }
    }

    @Test
    fun aRejectedCharacterWinsOverTheLengthLimit() {
        assertThat(validateDisplayName("a".repeat(41) + "\n"))
            .isEqualTo(DisplayNameResult.Rejected(DisplayNameRejection.LINE_BREAK))
    }

    private fun String.encode(): String = map { "\\u%04x".format(it.code) }.joinToString("")
}
