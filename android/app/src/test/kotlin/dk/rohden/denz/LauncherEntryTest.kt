package dk.rohden.denz

import android.content.Context
import android.content.Intent
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LauncherEntryTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun launcherShowsOneEntryNamedDenzWithAThemedAdaptiveIcon() {
        val packageManager = context.packageManager
        val launcherIntent =
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(context.packageName)

        val entries = packageManager.queryIntentActivities(launcherIntent, 0)

        assertThat(entries.map { it.loadLabel(packageManager).toString() }).containsExactly("Denz")
        val icon = entries.single().loadIcon(packageManager)
        assertThat(icon).isInstanceOf<AdaptiveIconDrawable>()
        assertThat((icon as AdaptiveIconDrawable).monochrome).isNotNull()
    }
}
