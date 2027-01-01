package dk.rohden.denz.screenshot

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToNode
import dk.rohden.denz.auth.data.AccountState
import dk.rohden.denz.calendar.ui.CalendarRoute
import dk.rohden.denz.calendar.ui.CalendarViewModel
import dk.rohden.denz.data.schedule.ScheduleDay
import dk.rohden.denz.data.schedule.ScheduleSnapshot
import dk.rohden.denz.data.schedule.ScheduleSource
import dk.rohden.denz.data.user.validateDisplayName
import dk.rohden.denz.designsystem.ProvideRegionalSettings
import dk.rohden.denz.exercises.ui.ExercisesTab
import dk.rohden.denz.exercises.ui.ExercisesUiState
import dk.rohden.denz.plan.ui.PlanScreen
import dk.rohden.denz.profile.ui.ProfileScreen
import dk.rohden.denz.profile.ui.ProfileUiState
import dk.rohden.denz.settings.data.parseLicencesIndex
import dk.rohden.denz.settings.ui.LicenceScreen
import dk.rohden.denz.settings.ui.LicenceUiState
import dk.rohden.denz.settings.ui.LicencesScreen
import dk.rohden.denz.settings.ui.LicencesUiState
import dk.rohden.denz.settings.ui.SETTINGS_CONTENT_TAG
import dk.rohden.denz.settings.ui.SETTINGS_RECOVERY_MODE_ROW_TAG
import dk.rohden.denz.settings.ui.SETTINGS_REST_SOUND_ROW_TAG
import dk.rohden.denz.settings.ui.SettingsScreen
import dk.rohden.denz.settings.ui.SettingsUiState
import dk.rohden.denz.testing.memoryDevicePreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.ParameterizedRobolectricTestRunner.Parameters
import java.io.File
import java.time.Clock
import java.time.LocalDate
import java.time.ZoneId

@RunWith(ParameterizedRobolectricTestRunner::class)
class PlaceholderScreensScreenshotTest(
    private val case: MatrixCase,
) {
    init {
        case.applyToEnvironment()
    }

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun planMatchesItsGoldenAndIsAccessible() {
        val viewModel = emptyCalendarViewModel()
        rule.setContent {
            MatrixHost {
                ProvideRegionalSettings {
                    PlanScreen(
                        onManageMuscleGroups = {},
                        onManageEquipment = {},
                        onManageVariations = {},
                        onNewExercise = {},
                        exercisesContent = { ExercisesTab(ExercisesUiState(), {}, {}, it) },
                        onNewGym = {},
                        onNewProgram = {},
                        programsContent = {},
                        gymsContent = {},
                        calendarContent = { padding, onGoToPrograms ->
                            CalendarRoute(viewModel, padding, onGoToPrograms)
                        },
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Plan", case)
    }

    @Test
    fun profileMatchesItsGoldenAndIsAccessible() {
        showProfile(ProfileUiState(displayName = "Aron Rohden", avatarInitial = "A"))

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Profile", case)
    }

    @Test
    fun profileWithoutANameMatchesItsGoldenAndIsAccessible() {
        showProfile(ProfileUiState())

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProfileNoName", case)
    }

    @Test
    fun profileWithAFortyCodePointNameMatchesItsGoldenAndIsAccessible() {
        showProfile(ProfileUiState(displayName = FORTY_CODE_POINT_NAME, avatarInitial = "A"))

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("ProfileLongName", case)
    }

    @Test
    fun settingsMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = SettingsUiState(versionName = "0.1.0", versionCode = 1),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                )
            }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Settings", case)
    }

    @Test
    fun settingsPlanningMatchesItsGoldenAndIsAccessible() {
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = SettingsUiState(versionName = "0.1.0", versionCode = 1),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                )
            }
        }
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(SETTINGS_RECOVERY_MODE_ROW_TAG))

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("SettingsPlanning", case)
    }

    @Test
    fun settingsRestEndRowsMatchTheirGoldenAndAreAccessible() {
        rule.setContent {
            MatrixHost {
                SettingsScreen(
                    uiState = SettingsUiState(versionName = "0.1.0", versionCode = 1),
                    onNavigateUp = {},
                    onWeightUnitSelect = {},
                    onDistanceUnitSelect = {},
                    onThemeSelect = {},
                    onOpenLicences = {},
                    onPbMinRepsSelect = {},
                )
            }
        }
        rule.onNodeWithTag(SETTINGS_CONTENT_TAG).performScrollToNode(hasTestTag(SETTINGS_REST_SOUND_ROW_TAG))

        rule.checkAccessibility(exemptingTheValueFieldsFromContrast(*reminderStyleAtTheSmallFontSize(case)))
        rule.captureMatrixScreenshot("SettingsRestEnd", case)
    }

    @Test
    fun licencesMatchesItsGoldenAndIsAccessible() {
        val components = parseLicencesIndex(File("src/main/res/raw/third_party_licences.json").readText())
        rule.setContent {
            MatrixHost { LicencesScreen(uiState = LicencesUiState(components), onNavigateUp = {}, onOpenLicence = {}) }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Licences", case)
    }

    @Test
    fun licenceMatchesItsGoldenAndIsAccessible() {
        val paragraphs =
            File(
                "src/main/res/raw/licence_apache_2_0.txt",
            ).readText().split(Regex("""\r?\n\s*\r?\n""")).filter(String::isNotBlank)
        rule.setContent {
            MatrixHost { LicenceScreen(uiState = LicenceUiState("Material Symbols", paragraphs), onNavigateUp = {}) }
        }

        rule.checkAccessibility()
        rule.captureMatrixScreenshot("Licence", case)
    }

    private fun showProfile(uiState: ProfileUiState) {
        rule.setContent {
            MatrixHost {
                ProfileScreen(
                    uiState.copy(account = AccountState.SignedOut),
                    onNameChange = ::validateDisplayName,
                    onOpenSettings = {},
                )
            }
        }
    }

    private fun emptyCalendarViewModel(): CalendarViewModel {
        val today = LocalDate.of(2026, 12, 31)
        val source =
            object : ScheduleSource {
                override fun observeProjections(horizonDays: Long): Flow<ScheduleSnapshot> =
                    flowOf(ScheduleSnapshot(ScheduleDay(today, ZoneId.of("UTC")), emptyList()))
            }
        return CalendarViewModel(source, memoryDevicePreferences(), Dispatchers.Unconfined, clock = Clock.systemUTC())
    }

    companion object {
        const val FORTY_CODE_POINT_NAME = "Anne-Katrine Rosenkrantz-Mortensen-Lunde"

        @JvmStatic
        @Parameters(name = "{0}")
        fun cases(): List<MatrixCase> = MatrixCase.all
    }
}
