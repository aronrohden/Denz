package dk.rohden.denz.designsystem

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DenzIconsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun everyRegistryEntryResolvesToADrawableResource() {
        DenzIcons.entries.forEach { icon ->
            assertThat(context.resources.getResourceTypeName(icon.drawable), name = icon.name).isEqualTo("drawable")
            assertThat(context.getDrawable(icon.drawable), name = icon.name).isNotNull()
        }
    }

    @Test
    fun everyMeaningMapsToItsOwnNamedIconResource() {
        val names = DenzIcons.entries.map { context.resources.getResourceEntryName(it.drawable) }

        assertThat(names.toSet().size).isEqualTo(DenzIcons.entries.size)
        assertThat(names.all { it.startsWith("ic_") }).isTrue()
        assertThat(context.resources.getResourceEntryName(DenzIcons.Settings.drawable)).isEqualTo("ic_settings")
    }
}
