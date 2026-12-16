package dk.rohden.denz.designsystem.theme

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class XmlColoursMatchThemeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    @Config(qualifiers = "notnight")
    fun lightXmlColoursEqualTheThemeConstants() {
        assertThat(colour(R.color.denz_surface)).isEqualTo(Mist.toArgb())
        assertThat(colour(R.color.denz_mist)).isEqualTo(Mist.toArgb())
        assertThat(colour(R.color.denz_fjord)).isEqualTo(Fjord.toArgb())
    }

    @Test
    @Config(qualifiers = "night")
    fun darkXmlColoursEqualTheThemeConstants() {
        assertThat(colour(R.color.denz_surface)).isEqualTo(DarkSurface.toArgb())
        assertThat(colour(R.color.denz_mist)).isEqualTo(Mist.toArgb())
        assertThat(colour(R.color.denz_fjord)).isEqualTo(Fjord.toArgb())
    }

    private fun colour(id: Int): Int = context.getColor(id)
}
