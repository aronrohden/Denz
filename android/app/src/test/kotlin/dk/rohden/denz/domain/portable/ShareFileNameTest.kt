package dk.rohden.denz.domain.portable

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Test

class ShareFileNameTest {
    @Test
    fun theNameGetsTheDenzExtension() {
        assertThat(shareFileName("Landmine Press")).isEqualTo("Landmine Press.denz.json")
    }

    @Test
    fun whatAFileSystemRejectsIsReplaced() {
        assertThat(shareFileName("Row / Pull: 90°?")).isEqualTo("Row _ Pull_ 90°_.denz.json")
        assertThat(shareFileName("a\\b*c\"d<e>f|g\u0000h\u202Ei\uD800")).isEqualTo("a_b_c_d_e_f_g_h_i_.denz.json")
        assertThat(shareFileName("../../etc")).isEqualTo("_.._etc.denz.json")
    }

    @Test
    fun aLongNameIsCutAtSixtyCodePoints() {
        assertThat(shareFileName("😀".repeat(70))).isEqualTo("😀".repeat(60) + ".denz.json")
        assertThat(shareFileName("a".repeat(59) + " b")).isEqualTo("a".repeat(59) + ".denz.json")
    }

    @Test
    fun aNameWithNothingLeftGetsAFallback() {
        assertThat(shareFileName(" .. ")).isEqualTo("Denz exercise.denz.json")
    }
}
