package dk.rohden.denz.testing

import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/** Reports an open software keyboard of [heightPx] to the composition, as the platform does. */
fun AndroidComposeTestRule<*, out ComponentActivity>.showKeyboard(heightPx: Int) {
    val ime = WindowInsetsCompat.Type.ime()
    val insets =
        WindowInsetsCompat
            .Builder()
            .setInsets(ime, Insets.of(0, 0, 0, heightPx))
            .setVisible(ime, true)
            .build()
    runOnUiThread {
        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        ViewCompat.dispatchApplyWindowInsets((content.getChildAt(0) as ViewGroup).getChildAt(0), insets)
    }
    waitForIdle()
}
