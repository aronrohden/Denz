package dk.rohden.denz

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.database.sqlite.SQLiteDatabase
import android.graphics.Color
import android.view.accessibility.AccessibilityEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.v2.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dk.rohden.denz.data.device.ThemePreference
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.FileInputStream

/**
 * Runs each seed/verify pair in order. Android Test Orchestrator starts a fresh app process for each method;
 * package data stays intact so each verify method reads the preceding method's durable state.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class ThemeStartupOrchestratorTest {
    private val application = ApplicationProvider.getApplicationContext<DenzApplication>()
    private val context: Context = application
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @get:Rule
    val composeRule = createEmptyComposeRule()

    private var activityScenario: ActivityScenario<MainActivity>? = null
    private var preserveSeededState = false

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
    fun cleanUpUnlessSeedingTheNextInvocation() {
        activityScenario?.close()
        if (preserveSeededState) return

        setDeviceNightMode("auto")
        runBlocking {
            application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM)
            application.devicePreferencesRepository.setWelcomeCardHandled(false)
        }
        setStoredDisplayName(null)
        setStoredUnits("kg", "km")
        instrumentation.runOnMainSync {
            application.themeApplier.apply(ThemePreference.SYSTEM)
        }
    }

    @Test
    fun test01_seedStaleSystemOverride() {
        seedStartupState(
            theme = ThemePreference.SYSTEM,
            deviceNightMode = "no",
            appNightMode = UiModeManager.MODE_NIGHT_YES,
        )
        preserveSeededState = true
    }

    @Test
    fun test02_verifyStaleSystemOverrideInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.SYSTEM,
            expectedNightMode = Configuration.UI_MODE_NIGHT_NO,
            expectedBackground = LIGHT_BACKGROUND,
        )
    }

    @Test
    fun test03_seedCompletedDarkStart() {
        seedStartupState(
            theme = ThemePreference.DARK,
            deviceNightMode = "no",
            appNightMode = UiModeManager.MODE_NIGHT_YES,
        )
        preserveSeededState = true
    }

    @Test
    fun test04_verifyCompletedDarkStartInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.DARK,
            expectedNightMode = Configuration.UI_MODE_NIGHT_YES,
            expectedBackground = DARK_BACKGROUND,
        )
    }

    @Test
    fun test05_seedCompletedLightStart() {
        seedStartupState(
            theme = ThemePreference.LIGHT,
            deviceNightMode = "yes",
            appNightMode = UiModeManager.MODE_NIGHT_NO,
        )
        preserveSeededState = true
    }

    @Test
    fun test06_verifyCompletedLightStartInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.LIGHT,
            expectedNightMode = Configuration.UI_MODE_NIGHT_NO,
            expectedBackground = LIGHT_BACKGROUND,
        )
    }

    @Test
    fun test07_seedInterruptedLightUpdateWithDarkStillApplied() {
        seedStartupState(
            theme = ThemePreference.LIGHT,
            deviceNightMode = "no",
            appNightMode = UiModeManager.MODE_NIGHT_YES,
        )
        preserveSeededState = true
    }

    @Test
    fun test08_verifyInterruptedLightUpdateInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.LIGHT,
            expectedNightMode = Configuration.UI_MODE_NIGHT_NO,
            expectedBackground = LIGHT_BACKGROUND,
        )
    }

    @Test
    fun test09_seedLightDarkLightSelection() {
        setDeviceNightMode("no")
        runBlocking {
            application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM)
        }
        instrumentation.runOnMainSync {
            application.themeApplier.apply(ThemePreference.SYSTEM)
        }
        awaitApplicationNightMode(Configuration.UI_MODE_NIGHT_NO)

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
            composeRule.waitUntil(10_000) {
                activityThemeIsReady(theme, expectedNightMode)
            }
        }
        awaitStoredTheme(ThemePreference.LIGHT)
        assertStoredTheme(ThemePreference.LIGHT)
        preserveSeededState = true
    }

    @Test
    fun test10_verifyLightDarkLightSelectionInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.LIGHT,
            expectedNightMode = Configuration.UI_MODE_NIGHT_NO,
            expectedBackground = LIGHT_BACKGROUND,
        )
    }

    @Test
    fun test11_seedInterruptedDarkUpdateWithLightStillApplied() {
        setDeviceNightMode("no")
        runBlocking {
            application.devicePreferencesRepository.setTheme(ThemePreference.DARK)
        }
        instrumentation.runOnMainSync {
            application.themeApplier.apply(ThemePreference.DARK)
        }
        setApplicationNightMode(UiModeManager.MODE_NIGHT_NO)
        awaitApplicationNightMode(Configuration.UI_MODE_NIGHT_NO)
        assertStoredTheme(ThemePreference.DARK)
        preserveSeededState = true
    }

    @Test
    fun test12_verifyInterruptedDarkUpdateInFreshProcess() {
        assertFreshProcessStartup(
            storedTheme = ThemePreference.DARK,
            expectedNightMode = Configuration.UI_MODE_NIGHT_YES,
            expectedBackground = DARK_BACKGROUND,
        )
    }

    @Test
    fun test13_seedDeviceRestartSettings() {
        setDeviceNightMode("no")
        runBlocking {
            application.devicePreferencesRepository.setTheme(ThemePreference.SYSTEM)
            application.devicePreferencesRepository.setWelcomeCardHandled(false)
        }
        instrumentation.runOnMainSync {
            application.themeApplier.apply(ThemePreference.SYSTEM)
        }
        awaitApplicationNightMode(Configuration.UI_MODE_NIGHT_NO)

        launchMainActivityFromLauncher()
        composeRule.onNodeWithText(context.getString(R.string.profile_title)).performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_settings)).performClick()
        composeRule.onNodeWithContentDescription("Weight unit, lb").performClick()
        composeRule.onNodeWithContentDescription("Distance unit, mi").performClick()
        setStoredDisplayName("Aron")
        composeRule.onNodeWithContentDescription("Theme, Dark").performClick()
        composeRule.waitUntil(10_000) {
            activityThemeIsReady(ThemePreference.DARK, Configuration.UI_MODE_NIGHT_YES)
        }
        runBlocking {
            application.devicePreferencesRepository.setWelcomeCardHandled(true)
        }

        composeRule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()
        composeRule.onNodeWithContentDescription("Distance unit, mi").assertIsSelected()
        composeRule.onNodeWithContentDescription("Theme, Dark").assertIsSelected()
        assertStoredTheme(ThemePreference.DARK)
        assertWelcomeCardHandled(true)
        preserveSeededState = true
    }

    @Test
    fun test14_verifyDeviceRestartSettingsInFreshProcess() {
        assertStoredTheme(ThemePreference.DARK)
        assertWelcomeCardHandled(true)
        assertDisplayName("Aron")
        assertStoredUnits("lb", "mi")

        assertFreshProcessStartup(
            storedTheme = ThemePreference.DARK,
            expectedNightMode = Configuration.UI_MODE_NIGHT_YES,
            expectedBackground = DARK_BACKGROUND,
        )
        composeRule.onNodeWithText(context.getString(R.string.profile_title)).performClick()
        composeRule.onNodeWithContentDescription(context.getString(R.string.action_settings)).performClick()

        composeRule.onNodeWithContentDescription("Weight unit, lb").assertIsSelected()
        composeRule.onNodeWithContentDescription("Distance unit, mi").assertIsSelected()
        composeRule.onNodeWithContentDescription("Theme, Dark").assertIsSelected()
        assertStoredTheme(ThemePreference.DARK)
        assertWelcomeCardHandled(true)
        assertActivityThemeReady(ThemePreference.DARK, Configuration.UI_MODE_NIGHT_YES)
    }

    private fun seedStartupState(
        theme: ThemePreference,
        deviceNightMode: String,
        appNightMode: Int,
    ) {
        setDeviceNightMode(deviceNightMode)
        runBlocking { application.devicePreferencesRepository.setTheme(theme) }
        instrumentation.runOnMainSync {
            application.themeApplier.apply(theme)
        }
        setApplicationNightMode(appNightMode)
        awaitApplicationNightMode(appNightMode.toConfigurationNightMode())
        assertStoredTheme(theme)
    }

    private fun assertFreshProcessStartup(
        storedTheme: ThemePreference,
        expectedNightMode: Int,
        expectedBackground: Int,
    ) {
        assertStoredTheme(storedTheme)
        launchMainActivityFromLauncher()
        composeRule.waitUntil(10_000) {
            activityThemeIsReady(storedTheme, expectedNightMode)
        }

        awaitFirstHomeFrame(expectedBackground)
        composeRule.onNodeWithText(context.getString(R.string.home_view_current)).assertIsDisplayed()
        assertActivityThemeReady(storedTheme, expectedNightMode)
        assertForegroundBackground(expectedBackground)
        assertStoredTheme(storedTheme)
    }

    private fun awaitFirstHomeFrame(expectedBackground: Int) {
        val homeText = context.getString(R.string.home_view_current)
        composeRule.waitUntil(10_000) {
            composeRule.onAllNodesWithText(homeText).fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText(homeText).assertIsDisplayed()
        assertBackgroundMatches(expectedBackground, captureForegroundBackground())
    }

    private fun activityThemeIsReady(
        theme: ThemePreference,
        expectedNightMode: Int,
    ): Boolean {
        val applicationUiMode = application.resources.configuration.uiMode
        return application.themeApplier.appliedTheme.value == theme &&
            applicationUiMode and Configuration.UI_MODE_NIGHT_MASK == expectedNightMode &&
            application.themeApplier.isReadyForConfiguration(
                applicationUiMode,
                android.content.res.Resources
                    .getSystem()
                    .configuration.uiMode,
            )
    }

    private fun assertActivityThemeReady(
        theme: ThemePreference,
        expectedNightMode: Int,
    ) {
        val applicationUiMode = application.resources.configuration.uiMode
        assertEquals(
            expectedNightMode,
            applicationUiMode and Configuration.UI_MODE_NIGHT_MASK,
        )
        assertEquals(theme, application.themeApplier.appliedTheme.value)
        assertTrue(
            application.themeApplier.isReadyForConfiguration(
                applicationUiMode,
                android.content.res.Resources
                    .getSystem()
                    .configuration.uiMode,
            ),
        )
    }

    private fun assertForegroundBackground(expectedBackground: Int) {
        var matchingFrames = 0
        runBlocking {
            withTimeout(5_000) {
                while (matchingFrames < 3) {
                    val frame = captureForegroundBackground()
                    assertBackgroundMatches(expectedBackground, frame)
                    matchingFrames++
                    delay(16)
                }
            }
        }
    }

    private fun assertBackgroundMatches(
        expected: Int,
        actual: Int,
    ) {
        val channelsMatch =
            kotlin.math.abs(Color.red(expected) - Color.red(actual)) <= 1 &&
                kotlin.math.abs(Color.green(expected) - Color.green(actual)) <= 1 &&
                kotlin.math.abs(Color.blue(expected) - Color.blue(actual)) <= 1
        assertTrue(
            "Expected ${expected.toHexString()} but was ${actual.toHexString()}",
            channelsMatch,
        )
    }

    private fun captureForegroundBackground(): Int {
        awaitForegroundActivityWindow()
        val screenshot = instrumentation.uiAutomation.takeScreenshot()
        return try {
            // The Home rows can place a status pill at the screen centre. Sample the background in their left margin.
            screenshot.getPixel(1, screenshot.height / 2)
        } finally {
            screenshot.recycle()
        }
    }

    private fun awaitForegroundActivityWindow() {
        runBlocking {
            withTimeout(5_000) {
                while (!mainActivityHasForegroundWindow()) {
                    delay(16)
                }
            }
        }
    }

    private fun mainActivityHasForegroundWindow(): Boolean {
        var activityWindowIsReady = activityScenario == null
        activityScenario?.onActivity { activity ->
            val decorView = activity.window.decorView
            activityWindowIsReady =
                decorView.isAttachedToWindow &&
                decorView.isShown &&
                decorView.hasWindowFocus()
        }
        return activityWindowIsReady &&
            instrumentation.uiAutomation.windows.any { window ->
                window.isActive && window.root?.packageName == context.packageName
            }
    }

    private fun assertStoredTheme(expected: ThemePreference) {
        assertEquals(
            expected,
            runBlocking {
                application.devicePreferencesRepository
                    .observe()
                    .first()
                    .theme
            },
        )
    }

    private fun awaitStoredTheme(expected: ThemePreference) {
        runBlocking {
            withTimeout(5_000) {
                application.devicePreferencesRepository
                    .observe()
                    .first { preferences -> preferences.theme == expected }
            }
        }
    }

    private fun assertWelcomeCardHandled(expected: Boolean) {
        assertEquals(
            expected,
            runBlocking {
                application.devicePreferencesRepository
                    .observe()
                    .first()
                    .welcomeCardHandled
            },
        )
    }

    private fun assertDisplayName(expected: String?) {
        assertEquals(expected, storedDisplayName())
    }

    private fun assertStoredUnits(
        expectedWeightUnit: String,
        expectedDistanceUnit: String,
    ) {
        val storedUnits = storedUnits()
        assertEquals(expectedWeightUnit, storedUnits?.first)
        assertEquals(expectedDistanceUnit, storedUnits?.second)
    }

    private fun setStoredUnits(
        weightUnit: String,
        distanceUnit: String,
    ) {
        openUserDatabase()?.use { database ->
            database.execSQL(
                "UPDATE user_preferences SET weight_unit = ?, distance_unit = ? WHERE deleted_at IS NULL",
                arrayOf(weightUnit, distanceUnit),
            )
        }
    }

    private fun storedUnits(): Pair<String, String>? =
        openUserDatabase()?.use { database ->
            database
                .rawQuery(
                    "SELECT weight_unit, distance_unit FROM user_preferences WHERE deleted_at IS NULL LIMIT 1",
                    null,
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        cursor.getString(0) to cursor.getString(1)
                    } else {
                        null
                    }
                }
        }

    private fun awaitApplicationNightMode(expectedNightMode: Int) {
        runBlocking {
            withTimeout(5_000) {
                while (
                    application.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK !=
                    expectedNightMode
                ) {
                    delay(16)
                }
            }
        }
    }

    private fun setApplicationNightMode(mode: Int) {
        instrumentation.runOnMainSync {
            checkNotNull(context.getSystemService(UiModeManager::class.java)).setApplicationNightMode(mode)
        }
    }

    private fun launchMainActivityFromLauncher() {
        activityScenario =
            ActivityScenario.launch(
                Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setClass(context, MainActivity::class.java),
            )
    }

    private fun setStoredDisplayName(displayName: String?) {
        openUserDatabase()?.use { database ->
            database.execSQL(
                "UPDATE user_profile SET display_name = ? WHERE deleted_at IS NULL",
                arrayOf(displayName),
            )
        }
    }

    private fun storedDisplayName(): String? =
        openUserDatabase()?.use { database ->
            database
                .rawQuery(
                    "SELECT display_name FROM user_profile WHERE deleted_at IS NULL LIMIT 1",
                    null,
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        }

    private fun openUserDatabase(): SQLiteDatabase? {
        val databaseFile = context.getDatabasePath("denz.db")
        if (databaseFile.exists()) {
            val database = SQLiteDatabase.openDatabase(databaseFile.path, null, SQLiteDatabase.OPEN_READWRITE)
            val tableExists =
                database
                    .rawQuery(
                        "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'user_profile'",
                        null,
                    ).use { cursor ->
                        cursor.moveToFirst()
                    }
            if (tableExists) return database
            database.close()
        }
        return null
    }

    private fun setDeviceNightMode(mode: String) {
        instrumentation.uiAutomation.executeShellCommand("cmd uimode night $mode").use { descriptor ->
            FileInputStream(descriptor.fileDescriptor).bufferedReader().useLines { lines ->
                lines.forEach { }
            }
        }
        instrumentation.waitForIdleSync()
    }

    private fun Int.toConfigurationNightMode(): Int =
        when (this) {
            UiModeManager.MODE_NIGHT_YES -> Configuration.UI_MODE_NIGHT_YES
            UiModeManager.MODE_NIGHT_NO -> Configuration.UI_MODE_NIGHT_NO
            else -> error("Unsupported app night mode: $this")
        }

    private fun Int.toHexString(): String = "#%08X".format(this)

    private companion object {
        val LIGHT_BACKGROUND = Color.rgb(237, 244, 245)
        val DARK_BACKGROUND = Color.rgb(26, 29, 18)
    }
}
