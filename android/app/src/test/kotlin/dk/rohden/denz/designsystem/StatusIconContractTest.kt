package dk.rohden.denz.designsystem

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import com.lemonappdev.konsist.api.Konsist
import dk.rohden.denz.R
import org.junit.Test
import java.io.File

class StatusIconContractTest {
    @Test
    fun anIndicatorCannotBeShownWithoutAnIconAndADescription() {
        val statusIcon = Konsist.scopeFromProduction().functions().single { it.name == "StatusIcon" }

        val required = statusIcon.parameters.filterNot { it.hasDefaultValue() }.map { it.name }

        assertThat(required).contains("icon")
        assertThat(required).contains("contentDescription")
        assertThat(
            statusIcon.parameters
                .single { it.name == "contentDescription" }
                .type.isNullable,
        ).isFalse()
    }

    @Test
    fun everyFitnessColourMeaningGoesThroughTheSameStatusIconContract() {
        val iconIds = FitnessMeaning.entries.map { R.drawable::class.java.getField(iconNameFor(it)).getInt(null) }
        val iconShapes = FitnessMeaning.entries.map { File("src/main/res/drawable/${iconNameFor(it)}.xml").readText() }

        assertThat(iconIds.toSet().size).isEqualTo(FitnessMeaning.entries.size)
        assertThat(iconShapes.toSet().size).isEqualTo(FitnessMeaning.entries.size)
    }

    // Exhaustive on purpose: a new FitnessMeaning must be given its own icon before this compiles.
    private fun iconNameFor(meaning: FitnessMeaning): String =
        when (meaning) {
            FitnessMeaning.PersonalRecord -> "ic_status_record"
            FitnessMeaning.GoalAchieved -> "ic_status_goal_achieved"
            FitnessMeaning.Missed -> "ic_status_missed"
            FitnessMeaning.ProgressOnTrack -> "ic_status_progress"
        }
}
