package dk.rohden.denz.programs.ui

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import kotlinx.coroutines.runBlocking
import org.junit.Test

class LargeProgramTest {
    @Test
    fun theRowsOfALargeProgramAreMappedToItsItems() {
        // A header, seven days and the row that adds one, for each phase.
        assertThat(programMapping(largeProgramRows())()).isEqualTo(27)
    }

    @Test
    fun theRefuseGateRefusesAReorderOfATypicalProgram() {
        val refuse = typicalProgramRefusal()

        assertThat(runBlocking { refuse(1) }).isNotNull()
    }
}
