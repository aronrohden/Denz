package dk.rohden.denz

import android.content.Context
import android.net.ConnectivityManager
import android.provider.Settings
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import assertk.assertThat
import assertk.assertions.isEqualTo
import dk.rohden.denz.designsystem.theme.DenzTypography
import dk.rohden.denz.testing.screenTitle
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class FirstLaunchFontsTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun firstHomeFrameWithoutNetworkShowsAllTextInTheBrandFontStacksWithTheBundledFallback() {
        Settings.Global.putInt(rule.activity.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 1)
        shadowOf(rule.activity.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager)
            .setActiveNetworkInfo(null)

        rule.activityRule.scenario.recreate()

        val title = rule.screenTitle(R.string.home_title)
        val toggle = rule.onNodeWithText(rule.activity.getString(R.string.home_view_current), useUnmergedTree = true)
        title.assertIsDisplayed()
        toggle.assertIsDisplayed()
        assertThat(title.textStyleFontFamily()).isEqualTo(DenzTypography.headlineSmall.fontFamily)
        assertThat(toggle.textStyleFontFamily()).isEqualTo(DenzTypography.labelLarge.fontFamily)
    }

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.textStyleFontFamily() =
        run {
            val results = mutableListOf<TextLayoutResult>()
            val measured =
                fetchSemanticsNode()
                    .config
                    .getOrNull(SemanticsActions.GetTextLayoutResult)
                    ?.action
                    ?.invoke(results)
            check(measured == true) { "Node exposes no text layout result" }
            results
                .single()
                .layoutInput.style.fontFamily
        }
}
