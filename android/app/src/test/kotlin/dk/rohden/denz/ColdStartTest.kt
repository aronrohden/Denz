package dk.rohden.denz

import android.util.TypedValue
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.testing.BRAND_DARK_SURFACE
import dk.rohden.denz.testing.renderedRootColor
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class ColdStartTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    @Config(qualifiers = "notnight")
    fun coldStartInLightThemeSplashesOnBrandLightThenShowsHome() {
        val brandLight = 0xFFEDF4F5.toInt()

        assertThat(themeValue(android.R.attr.windowSplashScreenBackground).data).isEqualTo(brandLight)
        assertThat(themeValue(android.R.attr.windowBackground).data).isEqualTo(brandLight)
        assertThat(themeValue(android.R.attr.windowSplashScreenAnimatedIcon).resourceId)
            .isEqualTo(R.mipmap.ic_launcher)
        rule.screenTitle(R.string.home_title).assertExists()
        rule.onNodeWithText(rule.activity.getString(R.string.home_view_current)).assertExists()
        assertThat(rule.renderedRootColor()).isEqualTo(brandLight)
    }

    @Test
    @Config(qualifiers = "night")
    fun coldStartInDarkThemeSplashesAndShowsHomeOnBrandDark() {
        assertThat(themeValue(android.R.attr.windowSplashScreenBackground).data).isEqualTo(BRAND_DARK_SURFACE)
        assertThat(themeValue(android.R.attr.windowBackground).data).isEqualTo(BRAND_DARK_SURFACE)
        rule.screenTitle(R.string.home_title).assertExists()
        rule.onNodeWithText(rule.activity.getString(R.string.home_view_current)).assertExists()
        assertThat(rule.renderedRootColor()).isEqualTo(BRAND_DARK_SURFACE)
    }

    private fun themeValue(attribute: Int): TypedValue {
        val value = TypedValue()
        rule.activity.theme.resolveAttribute(attribute, value, true)
        return value
    }
}
