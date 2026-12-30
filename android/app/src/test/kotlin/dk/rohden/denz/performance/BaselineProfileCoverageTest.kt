package dk.rohden.denz.performance

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import com.lemonappdev.konsist.api.Konsist
import org.junit.Test
import java.io.File

class BaselineProfileCoverageTest {
    private val baselineProfile = File("src/main/generated/baselineProfiles/baseline-prof.txt")

    @Test
    fun theCommittedProfileHasRulesForTheEntryPoints() {
        val missing = ENTRY_POINT_CLASSES.filterNot { baselineProfile.hasRulesFor(it) }

        assertThat(missing).isEmpty()
    }

    @Test
    fun theCommittedProfileHasRulesForEveryTopLevelScreen() {
        val screens = Konsist.scopeFromProduction().files.filter { it.hasPackage("..ui") && it.name.endsWith("Screen") }
        val screenClasses = screens.map { "${it.packagee?.name}.${it.name}Kt" }

        assertThat(screenClasses).containsAtLeast(*EXPECTED_SCREEN_CLASSES)
        assertThat(screenClasses.filterNot { baselineProfile.hasRulesFor(it) }).isEmpty()
    }

    // The Programs tab is a part of the Plan screen, so its file is not named as a screen.
    @Test
    fun theCommittedProfileHasRulesForTheProgramsTab() {
        assertThat(baselineProfile.hasRulesFor("dk.rohden.denz.programs.ui.ProgramsTabKt")).isTrue()
    }

    @Test
    fun theCommittedProfileHasRulesForTheCalendarTab() {
        assertThat(baselineProfile.hasRulesFor("dk.rohden.denz.calendar.ui.CalendarTabKt")).isTrue()
    }

    private fun File.hasRulesFor(className: String): Boolean {
        val descriptor = "L${className.replace('.', '/')};"
        return readLines()
            .map { it.trimStart('H', 'S', 'P') }
            .any { it == descriptor || it.startsWith("$descriptor->") }
    }

    private companion object {
        val EXPECTED_SCREEN_CLASSES =
            arrayOf(
                "dk.rohden.denz.exercises.ui.EquipmentEditorScreenKt",
                "dk.rohden.denz.exercises.ui.EquipmentListScreenKt",
                "dk.rohden.denz.exercises.ui.ExerciseEditorScreenKt",
                "dk.rohden.denz.exercises.ui.MuscleGroupEditorScreenKt",
                "dk.rohden.denz.exercises.ui.MuscleGroupsScreenKt",
                "dk.rohden.denz.exercises.ui.VariationEditorScreenKt",
                "dk.rohden.denz.exercises.ui.VariationsScreenKt",
                "dk.rohden.denz.gyms.ui.GymEditorScreenKt",
                "dk.rohden.denz.home.ui.HomeScreenKt",
                "dk.rohden.denz.plan.ui.PlanScreenKt",
                "dk.rohden.denz.profile.ui.ProfileScreenKt",
                "dk.rohden.denz.programs.ui.BlockEditorScreenKt",
                "dk.rohden.denz.programs.ui.ProgramScreenKt",
                "dk.rohden.denz.programs.ui.SessionScreenKt",
                "dk.rohden.denz.calendar.ui.SessionPreviewScreenKt",
                "dk.rohden.denz.settings.ui.SettingsScreenKt",
            )
        val ENTRY_POINT_CLASSES = listOf("dk.rohden.denz.DenzApplication", "dk.rohden.denz.MainActivity")
    }
}
