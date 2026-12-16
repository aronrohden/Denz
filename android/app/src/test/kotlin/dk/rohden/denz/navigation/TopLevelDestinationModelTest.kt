package dk.rohden.denz.navigation

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotEqualTo
import assertk.assertions.isNotNull
import dk.rohden.denz.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class TopLevelDestinationModelTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun destinationsAreOrderedHomePlanProfileAndStartAtHome() {
        assertThat(TopLevelDestination.entries.map { it.label })
            .isEqualTo(listOf(R.string.home_title, R.string.plan_title, R.string.profile_title))
        assertThat(TopLevelDestination.entries.first().graph).isEqualTo(HomeGraph)
    }

    @Test
    fun everyDestinationHasAMeaningNamedOutlinedAndSelectedIconThatLoads() {
        TopLevelDestination.entries.forEach { destination ->
            val name = context.resources.getResourceEntryName(destination.icon)
            assertThat(name).isEqualTo("ic_nav_${destination.name.lowercase()}")
            assertThat(context.resources.getResourceEntryName(destination.selectedIcon)).isEqualTo("${name}_selected")
            assertThat(context.getDrawable(destination.icon)).isNotNull()
            assertThat(context.getDrawable(destination.selectedIcon)).isNotNull()
            assertThat(destination.icon).isNotEqualTo(destination.selectedIcon)
        }
    }
}
