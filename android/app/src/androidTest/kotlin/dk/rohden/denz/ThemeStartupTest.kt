package dk.rohden.denz

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.view.ViewTreeObserver
import android.view.WindowInsetsController
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.WindowCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isSameInstanceAs
import assertk.assertions.isTrue
import dk.rohden.denz.data.device.ThemeApplier
import dk.rohden.denz.data.device.ThemePreference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.FileInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ThemeStartupTest {
    private val application = ApplicationProvider.getApplicationContext<DenzApplication>()
    private val context: Context = application
    private val devicePreferencesRepository = application.devicePreferencesRepository
    private val themeApplier = application.themeApplier
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var activityScenario: ActivityScenario<MainActivity>? = null

    @Before
    fun enableInteractiveWindowChecks() {
        instrumentation.uiAutomation.setServiceInfo(
            AccessibilityServiceInfo().apply {
                eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
                flags = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
                notificationTimeout = 0
            },
        )
    }

    @After
    fun restoreSystemTheme() {
        activityScenario?.close()
        setDeviceNightMode("auto")
        runBlocking { devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        instrumentation.runOnMainSync { themeApplier.apply(ThemePreference.SYSTEM) }
    }

    @Test
    fun completedDarkUpdateStartsWithDarkSplashAndHomeFrameOnALightPlatformMode() {
        assertThemeStartup(
            theme = ThemePreference.DARK,
            deviceNightMode = "no",
            expectedNightMode = Configuration.UI_MODE_NIGHT_YES,
            expectedBackground = Color.rgb(26, 29, 18),
        )
    }

    @Test
    fun completedLightUpdateStartsWithLightSplashAndHomeFrameOnADarkPlatformMode() {
        assertThemeStartup(
            theme = ThemePreference.LIGHT,
            deviceNightMode = "yes",
            expectedNightMode = Configuration.UI_MODE_NIGHT_NO,
            expectedBackground = Color.rgb(237, 244, 245),
        )
    }

    @Test
    fun splashRemainsUntilStoredThemeIsReappliedAfterPlatformDrift() {
        setDeviceNightMode("no")
        runBlocking { devicePreferencesRepository.setTheme(ThemePreference.DARK) }
        instrumentation.runOnMainSync {
            themeApplier.apply(ThemePreference.DARK)
        }
        instrumentation.runOnMainSync {
            applicationUiModeManager().setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
        }
        awaitApplicationNightMode(Configuration.UI_MODE_NIGHT_NO)

        launchMainActivityFromLauncher()
        activityScenario!!.onActivity { activity ->
            assertEquals(
                Configuration.UI_MODE_NIGHT_NO,
                activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
            )
            assertFalse(
                themeApplier.isReadyForConfiguration(
                    activity.resources.configuration.uiMode,
                    Resources.getSystem().configuration.uiMode,
                ),
            )
        }
        assertScreenshotBackground(Color.rgb(237, 244, 245))
        assertHomeNodeVisible(expected = false)

        composeRule.mainClock.autoAdvance = false
        try {
            themeApplier.start()
            awaitActivityTheme(ThemePreference.DARK, Configuration.UI_MODE_NIGHT_YES)
            assertScreenshotBackground(Color.rgb(237, 244, 245))
            assertHomeNodeVisible(expected = false)
        } finally {
            composeRule.mainClock.autoAdvance = true
        }
        composeRule.waitForIdle()
        assertActivityUsesTheme(ThemePreference.DARK, Configuration.UI_MODE_NIGHT_YES, Color.rgb(26, 29, 18))
    }

    @Test
    fun freshThemeApplierReconcilesStoredThemeBeforeActivityLaunch() {
        setDeviceNightMode("no")
        runBlocking { devicePreferencesRepository.setTheme(ThemePreference.DARK) }
        instrumentation.runOnMainSync {
            themeApplier.apply(ThemePreference.DARK)
        }
        instrumentation.runOnMainSync {
            applicationUiModeManager().setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
        }
        awaitApplicationNightMode(Configuration.UI_MODE_NIGHT_NO)
        assertEquals(
            Configuration.UI_MODE_NIGHT_NO,
            application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        )

        val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val startupThemeApplier =
                ThemeApplier(
                    devicePreferencesRepository,
                    startupScope,
                    setApplicationNightMode = { mode ->
                        instrumentation.runOnMainSync {
                            applicationUiModeManager().setApplicationNightMode(mode)
                        }
                    },
                )
            startupThemeApplier.start()
            runBlocking {
                withTimeout(5_000) {
                    startupThemeApplier.appliedTheme.filterNotNull().first { it == ThemePreference.DARK }
                    while (
                        application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                        Configuration.UI_MODE_NIGHT_YES
                    ) {
                        delay(20)
                    }
                }
            }
            instrumentation.waitForIdleSync()

            launchMainActivityFromLauncher()
            assertActivityUsesTheme(ThemePreference.DARK, Configuration.UI_MODE_NIGHT_YES, Color.rgb(26, 29, 18))
        } finally {
            startupScope.cancel()
        }
    }

    @Test
    fun freshSystemStartupReplacesAStaleDarkOverrideBeforeHomeAppears() {
        setDeviceNightMode("no")
        runBlocking { devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        instrumentation.runOnMainSync {
            applicationUiModeManager().setApplicationNightMode(UiModeManager.MODE_NIGHT_YES)
        }
        runBlocking {
            withTimeout(5_000) {
                while (
                    application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                    Configuration.UI_MODE_NIGHT_YES
                ) {
                    delay(20)
                }
            }
        }
        assertEquals(
            Configuration.UI_MODE_NIGHT_YES,
            application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK,
        )

        val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val startupThemeApplier =
                ThemeApplier(
                    devicePreferencesRepository,
                    startupScope,
                    setApplicationNightMode = { mode ->
                        instrumentation.runOnMainSync {
                            applicationUiModeManager().setApplicationNightMode(mode)
                        }
                    },
                )
            startupThemeApplier.start()
            runBlocking {
                withTimeout(5_000) {
                    startupThemeApplier.appliedTheme.filterNotNull().first { it == ThemePreference.SYSTEM }
                    while (
                        application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                        Configuration.UI_MODE_NIGHT_NO
                    ) {
                        delay(20)
                    }
                }
            }

            launchMainActivityFromLauncher()
            assertActivityUsesTheme(
                ThemePreference.SYSTEM,
                Configuration.UI_MODE_NIGHT_NO,
                Color.rgb(237, 244, 245),
            )
        } finally {
            startupScope.cancel()
        }
    }

    @Test
    fun lightDarkLightSelectionPersistsAndIsReappliedWhenTheActivityReopens() {
        setDeviceNightMode("no")
        runBlocking { devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        instrumentation.runOnMainSync { themeApplier.apply(ThemePreference.SYSTEM) }
        selectLightDarkLightInSettings()
        assertStoredTheme(ThemePreference.LIGHT)

        activityScenario?.close()
        activityScenario = null
        val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            reopenActivityWithStoredLightTheme(startupScope)
        } finally {
            startupScope.cancel()
        }
    }

    private fun selectLightDarkLightInSettings() {
        launchMainActivityFromLauncher()
        composeRule.onNodeWithText(context.getString(R.string.profile_title)).performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_settings)).performClick()

        listOf(
            ThemePreference.LIGHT to "Light",
            ThemePreference.DARK to "Dark",
            ThemePreference.LIGHT to "Light",
        ).forEach { (theme, label) ->
            composeRule.onNodeWithContentDescription("Theme, $label").performClick()
            val expectedNightMode =
                if (theme == ThemePreference.DARK) {
                    Configuration.UI_MODE_NIGHT_YES
                } else {
                    Configuration.UI_MODE_NIGHT_NO
                }
            composeRule.waitUntil(10_000) { activityHasTheme(theme, expectedNightMode) }
        }
    }

    private fun reopenActivityWithStoredLightTheme(startupScope: CoroutineScope) {
        val startupThemeApplier =
            ThemeApplier(
                devicePreferencesRepository,
                startupScope,
                setApplicationNightMode = { mode ->
                    instrumentation.runOnMainSync {
                        applicationUiModeManager().setApplicationNightMode(mode)
                    }
                },
            )
        startupThemeApplier.start()
        runBlocking {
            withTimeout(5_000) {
                startupThemeApplier.appliedTheme.filterNotNull().first { it == ThemePreference.LIGHT }
                while (
                    application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                    Configuration.UI_MODE_NIGHT_NO
                ) {
                    delay(20)
                }
            }
        }

        launchMainActivityFromLauncher()
        assertActivityUsesTheme(
            ThemePreference.LIGHT,
            Configuration.UI_MODE_NIGHT_NO,
            Color.rgb(237, 244, 245),
        )
        assertStoredTheme(ThemePreference.LIGHT)
        activityScenario!!.onActivity { activity ->
            val appearance =
                activity.window.decorView.windowInsetsController!!
                    .systemBarsAppearance
            assertEquals(true, appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS != 0)
            assertEquals(true, appearance and WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS != 0)
        }
    }

    private fun assertStoredTheme(expected: ThemePreference) {
        assertEquals(
            expected,
            runBlocking {
                withTimeout(5_000) {
                    devicePreferencesRepository.observe().first { preferences -> preferences.theme == expected }.theme
                }
            },
        )
    }

    private fun assertThemeStartup(
        theme: ThemePreference,
        deviceNightMode: String,
        expectedNightMode: Int,
        expectedBackground: Int,
    ) {
        setDeviceNightMode(deviceNightMode)
        runBlocking { devicePreferencesRepository.setTheme(theme) }
        instrumentation.runOnMainSync {
            themeApplier.apply(theme)
        }
        awaitApplicationNightMode(expectedNightMode)
        runBlocking {
            withTimeout(5_000) {
                themeApplier.appliedTheme.filterNotNull().first { it == theme }
            }
        }

        launchMainActivityFromLauncher()
        assertActivityUsesTheme(theme, expectedNightMode, expectedBackground)
    }

    private fun awaitApplicationNightMode(expectedNightMode: Int) {
        runBlocking {
            withTimeout(5_000) {
                while (
                    application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                    expectedNightMode
                ) {
                    delay(20)
                }
            }
        }
    }

    private fun assertActivityUsesTheme(
        theme: ThemePreference,
        expectedNightMode: Int,
        expectedBackground: Int,
    ) {
        awaitActivityTheme(theme, expectedNightMode)
        assertScreenshotBackground(expectedBackground)
        activityScenario!!.onActivity { activity ->
            val applicationNightMode = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            assertEquals(expectedNightMode, applicationNightMode)
            assertTrue(
                activity.themeApplier.isReadyForConfiguration(
                    activity.resources.configuration.uiMode,
                    Resources.getSystem().configuration.uiMode,
                ),
            )
            assertEquals(theme, activity.themeApplier.appliedTheme.value)
            val controller = activity.window.decorView.windowInsetsController
            val lightStatusBar =
                controller?.getSystemBarsAppearance()?.and(WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != 0
            assertEquals(expectedNightMode == Configuration.UI_MODE_NIGHT_NO, lightStatusBar)
        }

        instrumentation.waitForIdleSync()
        assertScreenshotBackground(expectedBackground)
        assertHomeNodeVisible(expected = true)
    }

    private fun awaitActivityTheme(
        theme: ThemePreference,
        expectedNightMode: Int,
    ) {
        runBlocking {
            withTimeout(5_000) {
                while (!activityHasTheme(theme, expectedNightMode)) {
                    delay(16)
                }
            }
        }
    }

    private fun activityHasTheme(
        theme: ThemePreference,
        expectedNightMode: Int,
    ): Boolean {
        var ready = false
        activityScenario!!.onActivity { activity ->
            val applicationUiMode = activity.resources.configuration.uiMode
            ready =
                activity.themeApplier.appliedTheme.value == theme &&
                applicationUiMode and Configuration.UI_MODE_NIGHT_MASK == expectedNightMode &&
                activity.themeApplier.isReadyForConfiguration(
                    applicationUiMode,
                    Resources.getSystem().configuration.uiMode,
                )
        }
        return ready
    }

    private fun assertHomeNodeVisible(expected: Boolean) {
        val homeText = context.getString(R.string.home_view_current)
        if (expected) {
            composeRule.onNodeWithText(homeText).assertIsDisplayed()
        } else {
            val root = instrumentation.uiAutomation.rootInActiveWindow
            val visible =
                root
                    ?.findAccessibilityNodeInfosByText(homeText)
                    ?.isNotEmpty() == true
            val activePackage = root?.packageName
            val visibleWindows =
                instrumentation.uiAutomation.windows.joinToString { "${it.type}:${it.root?.packageName}" }
            assertEquals("activePackage=$activePackage, windows=$visibleWindows", false, visible)
        }
    }

    private fun assertScreenshotBackground(expectedBackground: Int) {
        runBlocking {
            withTimeout(5_000) {
                while (!mainActivityHasForegroundWindow()) {
                    delay(16)
                }
            }
        }
        val activityFrameDrawn = CountDownLatch(1)
        activityScenario!!.onActivity { activity ->
            val decorView = activity.window.decorView
            val observer = decorView.viewTreeObserver
            var drawnFrames = 0
            val drawListener =
                object : ViewTreeObserver.OnDrawListener {
                    override fun onDraw() {
                        drawnFrames += 1
                        if (drawnFrames == 3) {
                            decorView.post {
                                if (observer.isAlive) observer.removeOnDrawListener(this)
                                activityFrameDrawn.countDown()
                            }
                        } else {
                            decorView.post { decorView.invalidate() }
                        }
                    }
                }
            observer.addOnDrawListener(drawListener)
            decorView.invalidate()
        }
        assertTrue("Activity did not draw before the startup screenshot", activityFrameDrawn.await(5, TimeUnit.SECONDS))
        instrumentation.waitForIdleSync()
        assertEquals(expectedBackground, awaitStableForegroundBackground())
    }

    private fun awaitStableForegroundBackground(): Int =
        runBlocking {
            withTimeout(5_000) {
                var previousPixel: Int? = null
                var consecutiveMatches = 0
                while (consecutiveMatches < 3) {
                    if (!mainActivityHasForegroundWindow()) {
                        previousPixel = null
                        consecutiveMatches = 0
                        delay(16)
                        continue
                    }

                    val screenshot = instrumentation.uiAutomation.takeScreenshot()
                    if (screenshot == null) {
                        previousPixel = null
                        consecutiveMatches = 0
                    } else {
                        val pixel =
                            try {
                                screenshot.getPixel(1, screenshot.height / 2)
                            } finally {
                                screenshot.recycle()
                            }
                        if (pixel == previousPixel) {
                            consecutiveMatches++
                        } else {
                            previousPixel = pixel
                            consecutiveMatches = 1
                        }
                    }
                    delay(16)
                }
                checkNotNull(previousPixel)
            }
        }

    private fun mainActivityHasForegroundWindow(): Boolean {
        var hasForegroundWindow = false
        activityScenario!!.onActivity { activity ->
            val decorView = activity.window.decorView
            hasForegroundWindow =
                decorView.isAttachedToWindow &&
                decorView.isShown &&
                decorView.hasWindowFocus()
        }
        return hasForegroundWindow &&
            instrumentation.uiAutomation.windows.any { window ->
                window.isActive && window.root?.packageName == context.packageName
            }
    }

    private fun applicationUiModeManager(): UiModeManager =
        checkNotNull(context.getSystemService(UiModeManager::class.java))

    private fun launchMainActivityFromLauncher() {
        activityScenario =
            ActivityScenario.launch(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClass(context, MainActivity::class.java),
            )
    }

    private fun setDeviceNightMode(mode: String) {
        instrumentation.uiAutomation.executeShellCommand("cmd uimode night $mode").use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).bufferedReader().useLines { lines ->
                lines.forEach { }
            }
        }
        instrumentation.waitForIdleSync()
    }
}

@RunWith(AndroidJUnit4::class)
class ThemeSelectionTest {
    private val application = ApplicationProvider.getApplicationContext<DenzApplication>()
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun startWithSystemThemeOnALightSystem() {
        setDeviceNightMode("no")
        runBlocking { application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        instrumentation.runOnMainSync { application.themeApplier.apply(ThemePreference.SYSTEM) }
        rule.waitUntil(5_000) {
            rule.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_NO
        }
    }

    @After
    fun restoreSystemTheme() {
        runBlocking { application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM) }
        setDeviceNightMode("auto")
        instrumentation.runOnMainSync { application.themeApplier.apply(ThemePreference.SYSTEM) }
    }

    @Test
    fun selectingDarkFromSettingsUpdatesTheLiveActivityAndSystemBars() {
        val activity = rule.activity
        openSettings(activity)

        val themeRowBounds =
            rule
                .onNodeWithText(activity.getString(R.string.settings_theme))
                .performScrollTo()
                .fetchSemanticsNode()
                .boundsInRoot
        rule.onNodeWithContentDescription("Theme, Dark").performClick()

        rule.waitUntil(10_000) {
            rule.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES &&
                application.themeApplier.appliedTheme.value == ThemePreference.DARK
        }

        val barController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(rule.activity).isSameInstanceAs(activity)
        assertThat(activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .isEqualTo(Configuration.UI_MODE_NIGHT_YES)
        assertThat(
            application.themeApplier.isReadyForConfiguration(
                activity.resources.configuration.uiMode,
                Resources.getSystem().configuration.uiMode,
            ),
        ).isTrue()
        assertThat(barController.isAppearanceLightStatusBars).isFalse()
        assertThat(barController.isAppearanceLightNavigationBars).isFalse()
        rule.onNodeWithText(activity.getString(R.string.settings_title)).assertIsDisplayed()
        rule.onNodeWithText(activity.getString(R.string.profile_title)).assertIsSelected()
        assertThat(
            rule
                .onNodeWithText(activity.getString(R.string.settings_theme))
                .fetchSemanticsNode()
                .boundsInRoot
                .top,
        ).isEqualTo(themeRowBounds.top)
    }

    @Test
    fun selectingLightKeepsTheAppLightWhenTheSystemChangesToDark() {
        val activity = rule.activity
        openSettings(activity)

        rule.onNodeWithContentDescription("Theme, Light").performClick()
        rule.waitUntil(10_000) {
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_NO &&
                application.themeApplier.appliedTheme.value == ThemePreference.LIGHT
        }

        assertThat(setDeviceNightMode("yes")).isEqualTo("Night mode: yes")

        val barController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
            .isEqualTo(Configuration.UI_MODE_NIGHT_NO)
        assertThat(application.themeApplier.appliedTheme.value).isEqualTo(ThemePreference.LIGHT)
        assertThat(
            application.themeApplier.isReadyForConfiguration(
                activity.resources.configuration.uiMode,
                Configuration.UI_MODE_NIGHT_YES,
            ),
        ).isTrue()
        assertThat(barController.isAppearanceLightStatusBars).isTrue()
        assertThat(barController.isAppearanceLightNavigationBars).isTrue()
        rule.onNodeWithText(activity.getString(R.string.settings_title)).assertIsDisplayed()
    }

    @Test
    fun systemSelectionFollowsDeviceNightChangesInBothDirections() {
        val activity = rule.activity
        openSettings(activity)
        rule.onNodeWithContentDescription("Theme, System").assertIsSelected()

        assertThat(setDeviceNightMode("yes")).isEqualTo("Night mode: yes")
        rule.waitUntil(10_000) {
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_YES
        }

        val darkBarController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(application.themeApplier.appliedTheme.value).isEqualTo(ThemePreference.SYSTEM)
        rule.onNodeWithContentDescription("Theme, System").assertIsSelected()
        assertThat(darkBarController.isAppearanceLightStatusBars).isFalse()
        assertThat(darkBarController.isAppearanceLightNavigationBars).isFalse()

        assertThat(setDeviceNightMode("no")).isEqualTo("Night mode: no")
        rule.waitUntil(10_000) {
            activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK ==
                Configuration.UI_MODE_NIGHT_NO
        }

        val lightBarController = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        assertThat(application.themeApplier.appliedTheme.value).isEqualTo(ThemePreference.SYSTEM)
        rule.onNodeWithContentDescription("Theme, System").assertIsSelected()
        assertThat(lightBarController.isAppearanceLightStatusBars).isTrue()
        assertThat(lightBarController.isAppearanceLightNavigationBars).isTrue()
    }

    private fun openSettings(activity: MainActivity) {
        rule.onNodeWithText(activity.getString(R.string.profile_title)).performClick()
        rule.onNodeWithContentDescription(activity.getString(R.string.action_settings)).performClick()
    }

    private fun setDeviceNightMode(mode: String): String {
        instrumentation.uiAutomation.executeShellCommand("cmd uimode night $mode").use { descriptor ->
            val result = FileInputStream(descriptor.fileDescriptor).bufferedReader().readText().trim()
            instrumentation.waitForIdleSync()
            return result
        }
    }
}
