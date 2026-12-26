package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import org.junit.Test

class PreScannerTest {
    private val invalid = PortableError.Invalid(InvalidCategory.STRUCTURE)

    private fun scan(text: String) = PreScanner.scan(text.encodeToByteArray())

    @Test
    fun plainJsonPasses() {
        val text = """ { "a": [1, -2.5e+3, true, false, null, "\"\u00e9\n"], "b": {} , "c": [] } """

        assertThat(scan(text)).isNull()
    }

    @Test
    fun brokenOrCutOffTextIsDamaged() {
        val broken =
            listOf(
                "",
                "   ",
                """{"a": 1""",
                """{"a": "b""",
                """{"a" 1}""",
                """{"a": 1,}""",
                """[1,]""",
                """[1 2]""",
                """{a: 1}""",
                """{"a": tru}""",
                """{"a": 01}""",
                """{"a": 1.}""",
                """{"a": 0x1p3}""",
                """{"a": 1d}""",
                """{"a": "\x"}""",
                """{"a": "\u00g1"}""",
                """{"a": "line${'\n'}break"}""",
                """{} {}""",
                """[}""",
            )

        for (text in broken) assertThat(scan(text), name = text).isEqualTo(PortableError.Damaged)
    }

    @Test
    fun bytesThatAreNotUtf8AreDamaged() {
        val bytes = byteArrayOf('"'.code.toByte(), 0xC3.toByte(), '"'.code.toByte())

        assertThat(PreScanner.scan(bytes)).isEqualTo(PortableError.Damaged)
    }

    @Test
    fun nestingIsLimited() {
        fun nested(depth: Int) = "[".repeat(depth) + "]".repeat(depth)

        assertThat(scan(nested(16))).isNull()
        assertThat(scan(nested(17))).isEqualTo(invalid)
        assertThat(scan(nested(10_000))).isEqualTo(invalid)
        assertThat(scan("""{"a":""".repeat(10_000))).isEqualTo(invalid)
    }

    @Test
    fun tokensAreLimited() {
        assertThat(scan("\"${"a".repeat(10_000)}\"")).isNull()
        assertThat(scan("\"${"a".repeat(10_001)}\"")).isEqualTo(invalid)
        assertThat(scan("\"${"a".repeat(900_000)}\"")).isEqualTo(invalid)
        assertThat(scan("1".repeat(10_001))).isEqualTo(invalid)
    }

    @Test
    fun aRepeatedKeyIsRefusedHoweverItIsWritten() {
        assertThat(scan("""{"name": "a", "name": "b"}""")).isEqualTo(invalid)
        assertThat(scan("""{"name": "a", "n\u0061me": "b"}""")).isEqualTo(invalid)
        assertThat(scan("""[{"name": "a"}, {"name": "a"}]""")).isNull()
    }

    @Test
    fun specialNumbersAreRefused() {
        for (number in listOf("NaN", "Infinity", "-Infinity")) {
            assertThat(scan("""{"a": $number}"""), name = number).isEqualTo(invalid)
        }
    }
}
