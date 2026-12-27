package dk.rohden.denz.performance

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.isEmpty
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
                "dk.rohden.denz.settings.ui.SettingsScreenKt",
            )
        val ENTRY_POINT_CLASSES = listOf("dk.rohden.denz.DenzApplication", "dk.rohden.denz.MainActivity")
    }
}
