package dk.rohden.denz

import android.graphics.Rect
import android.view.View
import android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
import android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import assertk.assertThat
import assertk.assertions.isEqualTo
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EdgeToEdgeWindowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appContentIsLaidOutOverTheWholeWindowBehindTheSystemBars() {
        val (contentBounds, windowBounds) =
            rule.runOnIdle {
                val content = rule.activity.findViewById<View>(android.R.id.content)
                val origin = IntArray(2).also(content::getLocationOnScreen)
                Rect(origin[0], origin[1], origin[0] + content.width, origin[1] + content.height) to
                    rule.activity.windowManager.currentWindowMetrics.bounds
            }

        assertThat(contentBounds).isEqualTo(windowBounds)
    }

    @Test
    fun theWindowResizesForTheKeyboardSoContentCanStayAboveIt() {
        val adjustMode = rule.runOnIdle { rule.activity.window.attributes.softInputMode and SOFT_INPUT_MASK_ADJUST }

        assertThat(adjustMode).isEqualTo(SOFT_INPUT_ADJUST_RESIZE)
    }
}
