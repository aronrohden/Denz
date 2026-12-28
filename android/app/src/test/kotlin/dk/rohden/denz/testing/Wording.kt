package dk.rohden.denz.testing

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import dk.rohden.denz.programs.ui.ResourceSessionWording

/** The wording of session rows from the app's resources, as the app makes it. */
fun testWording() = ResourceSessionWording(ApplicationProvider.getApplicationContext<Context>())
