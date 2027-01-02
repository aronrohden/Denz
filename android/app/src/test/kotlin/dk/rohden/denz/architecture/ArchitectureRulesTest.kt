package dk.rohden.denz.architecture

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isTrue
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import dk.rohden.denz.data.sync.SyncEntityType
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

abstract class ArchitectureRulesTestSupport {
    @get:Rule
    val folder = TemporaryFolder()

    protected fun scopeOf(
        relativePath: String,
        source: String,
    ): KoScope {
        val file = folder.root.resolve(relativePath)
        file.parentFile?.mkdirs()
        file.writeText(source)
        return Konsist.scopeFromExternalDirectory(folder.root.path)
    }
}

class ArchitectureTextAndLayerRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun hardCodedTextIsCaughtAndNamesItsLocation() {
        val scope =
            scopeOf(
                "home/ui/Greeting.kt",
                """
                package dk.rohden.denz.home.ui

                @Composable
                fun Greeting() {
                    Text("Hello")
                }
                """.trimIndent(),
            )

        val violations = hardCodedTextViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Greeting.kt")
    }

    @Test
    fun stringResourceTextIsAllowed() {
        val scope =
            scopeOf(
                "home/ui/Greeting.kt",
                """
                package dk.rohden.denz.home.ui

                @Composable
                fun Greeting() {
                    Text(stringResource(R.string.greeting))
                }
                """.trimIndent(),
            )

        assertThat(hardCodedTextViolations(scope)).isEmpty()
    }

    @Test
    fun previewFunctionTextIsExempt() {
        val scope =
            scopeOf(
                "home/ui/GreetingPreview.kt",
                """
                package dk.rohden.denz.home.ui

                @Preview
                @Composable
                fun GreetingPreview() {
                    Text("Hello")
                }
                """.trimIndent(),
            )

        assertThat(hardCodedTextViolations(scope)).isEmpty()
    }

    @Test
    fun hardCodedContentDescriptionIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Logo.kt",
                """
                package dk.rohden.denz.home.ui

                @Composable
                fun Logo() {
                    Icon(painter = icon, contentDescription = "Logo")
                }
                """.trimIndent(),
            )

        val violations = hardCodedTextViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Logo.kt")
    }

    @Test
    fun hardCodedLabelIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Field.kt",
                """
                package dk.rohden.denz.home.ui

                @Composable
                fun Field() {
                    TextField(value = value, onValueChange = change, label = "Weight")
                }
                """.trimIndent(),
            )

        val violations = hardCodedTextViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Field.kt")
    }

    @Test
    fun dynamicColourIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Colours.kt",
                """
                package dk.rohden.denz.home.ui

                fun scheme(context: Context) = dynamicLightColorScheme(context)
                """.trimIndent(),
            )

        val violations = dynamicColourViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Colours.kt")
    }

    @Test
    fun colourLiteralOutsideTheThemeIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Palette.kt",
                """
                package dk.rohden.denz.home.ui

                val accent = Color(0xFF123456)
                """.trimIndent(),
            )

        val violations = colourLiteralViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Palette.kt")
    }

    @Test
    fun colourLiteralInTheDesignsystemThemeIsAllowed() {
        val scope =
            scopeOf(
                "designsystem/theme/Color.kt",
                """
                package dk.rohden.denz.designsystem.theme

                val fjord = Color(0xFF606342)
                """.trimIndent(),
            )

        assertThat(colourLiteralViolations(scope)).isEmpty()
    }

    @Test
    fun materialIconsImportIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Icons.kt",
                """
                package dk.rohden.denz.home.ui

                import androidx.compose.material.icons.Icons
                """.trimIndent(),
            )

        val violations = materialIconsViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Icons.kt")
    }

    @Test
    fun aDrawableReferenceOutsideTheIconRegistryIsCaught() {
        scopeOf(
            "home/ui/Gear.kt",
            """
            package dk.rohden.denz.home.ui

            val gear = R.drawable.ic_settings
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "designsystem/DenzIcons.kt",
                """
                package dk.rohden.denz.designsystem

                val settings = R.drawable.ic_settings
                """.trimIndent(),
            )

        val violations = drawableReferenceViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Gear.kt")
    }

    @Test
    fun experimentalMaterialOptInOutsideTheDesignsystemIsCaught() {
        val scope =
            scopeOf(
                "home/ui/Tooltips.kt",
                """
                package dk.rohden.denz.home.ui

                @OptIn(ExperimentalMaterial3Api::class)
                fun tooltips() = Unit
                """.trimIndent(),
            )

        val violations = experimentalOptInViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Tooltips.kt")
    }

    @Test
    fun designsystemImportingAFeatureIsCaught() {
        val scope =
            scopeOf(
                "designsystem/Banner.kt",
                """
                package dk.rohden.denz.designsystem

                import dk.rohden.denz.home.ui.HomeScreen
                """.trimIndent(),
            )

        val violations = layerDirectionViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Banner.kt")
    }

    @Test
    fun featureDataImportingUiIsCaught() {
        val scope =
            scopeOf(
                "home/data/HomeRepository.kt",
                """
                package dk.rohden.denz.home.data

                import dk.rohden.denz.home.ui.HomeUiState
                """.trimIndent(),
            )

        val violations = layerDirectionViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeRepository.kt")
    }

    @Test
    fun featureImportingAnotherFeaturesUiIsCaught() {
        val scope =
            scopeOf(
                "plan/ui/PlanScreen.kt",
                """
                package dk.rohden.denz.plan.ui

                import dk.rohden.denz.home.ui.HomeScreen
                """.trimIndent(),
            )

        val violations = layerDirectionViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("PlanScreen.kt")
    }

    @Test
    fun featureMayImportRecoveryUiButRecoveryUiCannotImportAFeature() {
        val allowed =
            scopeOf(
                "programs/ui/ProgramScreen.kt",
                """
                package dk.rohden.denz.programs.ui

                import dk.rohden.denz.recovery.ui.RecoveryWarningPill
                """.trimIndent(),
            )

        assertThat(layerDirectionViolations(allowed)).isEmpty()

        val forbidden =
            scopeOf(
                "recovery/ui/RecoveryWarningPill.kt",
                """
                package dk.rohden.denz.recovery.ui

                import dk.rohden.denz.programs.ui.ProgramScreen
                """.trimIndent(),
            )

        assertThat(layerDirectionViolations(forbidden)).hasSize(1)
        assertThat(layerDirectionViolations(forbidden).single()).contains("RecoveryWarningPill.kt")
    }

    @Test
    fun profileMayHostTheAccountUi() {
        val scope =
            scopeOf(
                "profile/ui/ProfileScreen.kt",
                """
                package dk.rohden.denz.profile.ui

                import dk.rohden.denz.auth.data.AccountRepository
                import dk.rohden.denz.auth.data.AccountState
                import dk.rohden.denz.auth.ui.AccountSection
                """.trimIndent(),
            )

        assertThat(layerDirectionViolations(scope)).isEmpty()
        assertThat(accountBoundaryViolations(scope)).isEmpty()
    }

    @Test
    fun profileMayHostTheSyncStatusAndNoOtherFeatureMay() {
        val allowed =
            scopeOf(
                "profile/ui/ProfileScreen.kt",
                """
                package dk.rohden.denz.profile.ui

                import dk.rohden.denz.sync.ui.SyncStatusLine
                """.trimIndent(),
            )

        assertThat(layerDirectionViolations(allowed)).isEmpty()

        val beyond =
            scopeOf(
                "home/ui/HomeScreen.kt",
                """
                package dk.rohden.denz.home.ui

                import dk.rohden.denz.sync.ui.SyncStatusLine
                """.trimIndent(),
            )

        assertThat(layerDirectionViolations(beyond).filter { "HomeScreen.kt" in it }).hasSize(1)
    }

    @Test
    fun profileUsingOtherAccountDataIsCaught() {
        val scope =
            scopeOf(
                "profile/ui/ProfileViewModel.kt",
                """
                package dk.rohden.denz.profile.ui

                import dk.rohden.denz.auth.data.AuthClient
                """.trimIndent(),
            )

        assertThat(accountBoundaryViolations(scope)).hasSize(1)
    }

    @Test
    fun syncDataMayAskForTheAccountAndNothingElseOfAuth() {
        val allowed =
            scopeOf(
                "sync/data/SyncEngine.kt",
                """
                package dk.rohden.denz.sync.data

                import dk.rohden.denz.auth.data.AccountRepository
                import dk.rohden.denz.auth.data.AccountState
                """.trimIndent(),
            )

        assertThat(accountBoundaryViolations(allowed)).isEmpty()

        scopeOf(
            "sync/data/SyncScheduler.kt",
            """
            package dk.rohden.denz.sync.data

            import dk.rohden.denz.auth.data.AccountLinkStore
            """.trimIndent(),
        )
        val beyond =
            scopeOf(
                "sync/ui/SyncStatusLine.kt",
                """
                package dk.rohden.denz.sync.ui

                import dk.rohden.denz.auth.data.AccountRepository
                """.trimIndent(),
            )

        val violations = accountBoundaryViolations(beyond)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).contains("SyncScheduler.kt")
        assertThat(violations.joinToString()).contains("SyncStatusLine.kt")
    }

    @Test
    fun anotherFeatureOrSharedDataUsingAuthIsCaught() {
        scopeOf(
            "home/ui/HomeScreen.kt",
            """
            package dk.rohden.denz.home.ui

            import dk.rohden.denz.auth.ui.AccountSection
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "data/user/LocalUserRepository.kt",
                """
                package dk.rohden.denz.data.user

                import dk.rohden.denz.auth.data.AccountState
                """.trimIndent(),
            )

        assertThat(accountBoundaryViolations(scope)).hasSize(2)
        assertThat(layerDirectionViolations(scope)).hasSize(1)
    }

    @Test
    fun domainImportingAndroidIsCaught() {
        val scope =
            scopeOf(
                "domain/format/Clock.kt",
                """
                package dk.rohden.denz.domain.format

                import android.content.Context
                """.trimIndent(),
            )

        val violations = domainPurityViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Clock.kt")
    }

    @Test
    fun domainImportingAFeatureIsCaught() {
        val scope =
            scopeOf(
                "domain/format/Formatter.kt",
                """
                package dk.rohden.denz.domain.format

                import dk.rohden.denz.home.ui.HomeScreen
                """.trimIndent(),
            )

        val violations = domainPurityViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Formatter.kt")
    }

    @Test
    fun runBlockingInUiIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeLoader.kt",
                """
                package dk.rohden.denz.home.ui

                fun load() = runBlocking { 1 }
                """.trimIndent(),
            )

        val violations = blockingIoInUiViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeLoader.kt")
    }

    @Test
    fun hardCodedIoDispatcherInUiIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                val context = Dispatchers.IO
                """.trimIndent(),
            )

        val violations = blockingIoInUiViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeViewModel.kt")
    }

    @Test
    fun fileNetworkAndRoomImportsInUiAreCaught() {
        val scope =
            scopeOf(
                "home/ui/Imports.kt",
                """
                package dk.rohden.denz.home.ui

                import java.io.File
                import java.net.URL
                import androidx.room.Dao
                """.trimIndent(),
            )

        val violations = blockingIoInUiViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Imports.kt")
    }
}

class ArchitectureStateRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun uiStateThatIsNotAnImmutableDataClassIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeUiState.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeUiState(var title: String)
                """.trimIndent(),
            )

        val violations = uiStateViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeUiState.kt")
    }

    @Test
    fun dataUiStateWithAMutablePropertyIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeUiState.kt",
                """
                package dk.rohden.denz.home.ui

                data class HomeUiState(val title: String, var selected: Boolean)
                """.trimIndent(),
            )

        val violations = uiStateViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeUiState.kt")
    }

    @Test
    fun viewModelOutsideUiIsCaught() {
        val scope =
            scopeOf(
                "home/data/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.data

                class HomeViewModel : ViewModel() {
                    val uiState: StateFlow<Int> = state
                }
                """.trimIndent(),
            )

        val violations = viewModelViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeViewModel.kt")
    }

    @Test
    fun viewModelNotExtendingTheAndroidxViewModelIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel {
                    val uiState: StateFlow<Int> = state
                }
                """.trimIndent(),
            )

        val violations = viewModelViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeViewModel.kt")
    }

    @Test
    fun viewModelWithoutAUiStateFlowIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel : ViewModel() {
                    val title: StateFlow<String> = state
                }
                """.trimIndent(),
            )

        val violations = viewModelViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeViewModel.kt")
    }

    @Test
    fun viewModelExposingAPublicMutableFlowIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel : ViewModel() {
                    val uiState: StateFlow<Int> = state
                    val events: MutableSharedFlow<Int> = MutableSharedFlow()
                }
                """.trimIndent(),
            )

        val violations = viewModelViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("HomeViewModel.kt")
    }

    @Test
    fun viewModelWithInferredUiStateFlowIsAllowed() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel : ViewModel() {
                    private val _uiState = MutableStateFlow(HomeUiState())
                    val uiState = _uiState.asStateFlow()
                }
                """.trimIndent(),
            )

        assertThat(viewModelViolations(scope)).isEmpty()
    }

    @Test
    fun viewModelExposingAnInferredPublicMutableFlowIsCaught() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel : ViewModel() {
                    val uiState: StateFlow<Int> = state
                    val events = MutableSharedFlow<Int>()
                }
                """.trimIndent(),
            )

        val violations = viewModelViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("public mutable")
    }

    @Test
    fun compliantViewModelAndUiStateAreAllowed() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                data class HomeUiState(val title: String = "")

                class HomeViewModel : ViewModel() {
                    private val mutableState: MutableStateFlow<HomeUiState> = MutableStateFlow(HomeUiState())
                    val uiState: StateFlow<HomeUiState> = mutableState.asStateFlow()
                }
                """.trimIndent(),
            )

        assertThat(viewModelViolations(scope)).isEmpty()
        assertThat(uiStateViolations(scope)).isEmpty()
    }
}

class ArchitectureBoundaryRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun fileOutsideTheAppPackageIsCaught() {
        val scope =
            scopeOf(
                "stray/Stray.kt",
                """
                package com.example.stray

                class Stray
                """.trimIndent(),
            )

        val violations = packageLayoutViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Stray.kt")
    }

    @Test
    fun featurePackageWithoutUiOrDataLayerIsCaught() {
        val scope =
            scopeOf(
                "home/Helpers.kt",
                """
                package dk.rohden.denz.home

                class Helpers
                """.trimIndent(),
            )

        val violations = packageLayoutViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Helpers.kt")
    }

    @Test
    fun diAndSharedDataPackagesAreAllowed() {
        scopeOf(
            "di/TimeModule.kt",
            """
            package dk.rohden.denz.di

            class TimeModule
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "data/sync/SyncedMetadata.kt",
                """
                package dk.rohden.denz.data.sync

                class SyncedMetadata
                """.trimIndent(),
            )

        assertThat(packageLayoutViolations(scope)).isEmpty()
    }

    @Test
    fun uiImportingRoomOrSyncedStorageTypesIsCaught() {
        val scope =
            scopeOf(
                "profile/ui/ProfileScreen.kt",
                """
                package dk.rohden.denz.profile.ui

                import androidx.room.Dao
                import dk.rohden.denz.data.user.UserProfileEntity
                """.trimIndent(),
            )

        assertThat(uiStorageViolations(scope)).hasSize(1)
    }

    @Test
    fun calendarAndScheduleUiCannotImportDaosOrEntities() {
        scopeOf(
            "calendar/ui/Calendar.kt",
            """
            package dk.rohden.denz.calendar.ui

            import dk.rohden.denz.data.schedule.ProgramRunDao
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "schedule/ui/Start.kt",
                """
                package dk.rohden.denz.schedule.ui

                import dk.rohden.denz.data.schedule.ProgramRunEntity
                """.trimIndent(),
            )

        assertThat(uiStorageViolations(scope)).hasSize(2)
    }

    @Test
    fun schedulingPackagesAreAllowedAndTheDomainStaysPure() {
        scopeOf(
            "domain/schedule/Projection.kt",
            """
            package dk.rohden.denz.domain.schedule

            import dk.rohden.denz.domain.program.Program
            import java.time.LocalDate
            """.trimIndent(),
        )
        scopeOf(
            "data/schedule/ScheduleRepository.kt",
            """
            package dk.rohden.denz.data.schedule

            class ScheduleRepository
            """.trimIndent(),
        )
        scopeOf(
            "schedule/ui/StartDateSheet.kt",
            """
            package dk.rohden.denz.schedule.ui

            class StartDateSheet
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "calendar/ui/CalendarScreen.kt",
                """
                package dk.rohden.denz.calendar.ui

                class CalendarScreen
                """.trimIndent(),
            )

        assertThat(packageLayoutViolations(scope)).isEmpty()
        assertThat(domainPurityViolations(scope)).isEmpty()
    }

    @Test
    fun onlyTheScheduleWritersCanWriteScheduleDaos() {
        scopeOf(
            "data/program/PlanWriter.kt",
            """
            package dk.rohden.denz.data.program

            class PlanWriter {
                fun start() = database.programRunDao().insert(run)
            }
            """.trimIndent(),
        )
        scopeOf(
            "data/schedule/ScheduleWriter.kt",
            """
            package dk.rohden.denz.data.schedule

            class ScheduleWriter {
                fun write() = database.scheduleDecisionDao().update(decision)
            }
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "calendar/data/BadWriter.kt",
                """
                package dk.rohden.denz.calendar.data

                fun write() = database.programRunDao().insert(run)
                """.trimIndent(),
            )

        assertThat(scheduleWriteViolations(scope)).hasSize(1)
        assertThat(scheduleWriteViolations(scope).single()).contains("BadWriter.kt")
    }

    @Test
    fun scheduleDomainCannotReadTheSystemDateOrZone() {
        scopeOf(
            "domain/schedule/ScheduleProjector.kt",
            """
            package dk.rohden.denz.domain.schedule

            fun project() = LocalDate.now() to ZoneId.systemDefault()
            """.trimIndent(),
        )

        val scope =
            scopeOf(
                "domain/schedule/SequenceWalker.kt",
                """
                package dk.rohden.denz.domain.schedule

                fun walk() = LocalDate.now()
                """.trimIndent(),
            )

        assertThat(scheduleTimeSourceViolations(scope)).hasSize(2)
    }

    @Test
    fun dataImportingUiAndComposeIsCaught() {
        val scope =
            scopeOf(
                "data/user/UserProfileRepository.kt",
                """
                package dk.rohden.denz.data.user

                import androidx.compose.runtime.Composable
                import dk.rohden.denz.profile.ui.ProfileScreen
                """.trimIndent(),
            )

        assertThat(dataPurityViolations(scope)).hasSize(1)
    }

    @Test
    fun featureDataImportingComposeIsCaught() {
        val scope =
            scopeOf(
                "home/data/HomeRepository.kt",
                """
                package dk.rohden.denz.home.data

                import androidx.compose.runtime.Composable
                """.trimIndent(),
            )

        assertThat(dataPurityViolations(scope)).hasSize(1)
    }

    @Test
    fun directClockAndUuidCallsOutsideDiAreCaught() {
        scopeOf(
            "home/data/Time.kt",
            """
            package dk.rohden.denz.home.data

            val current = Instant.now()
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "profile/data/Ids.kt",
                """
                package dk.rohden.denz.profile.data

                val id = UUID.randomUUID()
                """.trimIndent(),
            )

        assertThat(directClockOrUuidViolations(scope)).hasSize(2)
    }

    @Test
    fun loggingWorkoutContentIsCaught() {
        scopeOf(
            "domain/workout/Workout.kt",
            """
            package dk.rohden.denz.domain.workout

            import android.util.Log

            fun report(workout: Workout) = Log.d("workout", workout.name)
            """.trimIndent(),
        )
        scopeOf(
            "data/workout/WorkoutWriter.kt",
            """
            package dk.rohden.denz.data.workout

            fun report(set: WorkoutSet) = println(set.values)
            """.trimIndent(),
        )
        scopeOf(
            "workout/ui/WorkoutViewModel.kt",
            """
            package dk.rohden.denz.workout.ui

            fun report(state: WorkoutUiState) = println(state.name)
            """.trimIndent(),
        )
        assertThat(loggingViolations(scopeOf("domain/workout/Clean.kt", "package dk.rohden.denz.domain.workout")))
            .hasSize(3)
    }

    @Test
    fun loggingWhereWorkoutContentIsShownOrImportedIsCaught() {
        scopeOf(
            "logdetail/ui/LogDetailViewModel.kt",
            """
            package dk.rohden.denz.logdetail.ui

            import android.util.Log

            fun report(note: String) = Log.i("log", note)
            """.trimIndent(),
        )
        scopeOf(
            "navigation/WorkoutUndo.kt",
            """
            package dk.rohden.denz.navigation

            import dk.rohden.denz.data.workout.ClosedWorkout

            fun report(closed: ClosedWorkout) = println(closed.name)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "designsystem/WorkoutTexts.kt",
                """
                package dk.rohden.denz.designsystem

                import dk.rohden.denz.domain.workout.SetValues

                fun report(values: SetValues) = System.out.print(values)
                """.trimIndent(),
            )

        assertThat(loggingViolations(scope)).hasSize(3)
    }

    @Test
    fun loggingInLocalDataAndAccountUiIsCaught() {
        scopeOf(
            "data/user/UserProfileRepository.kt",
            """
            package dk.rohden.denz.data.user

            import android.util.Log

            fun report() = Log.d("user", "local")
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "settings/ui/SettingsScreen.kt",
                """
                package dk.rohden.denz.settings.ui

                fun report() = println("settings")
                """.trimIndent(),
            )

        assertThat(loggingViolations(scope)).hasSize(2)
    }

    @Test
    fun loggingATokenEmailOrPasscodeInAuthIsCaught() {
        scopeOf(
            "auth/data/Tokens.kt",
            """
            package dk.rohden.denz.auth.data

            import android.util.Log

            fun report(token: String) = Log.d("auth", token)
            """.trimIndent(),
        )
        scopeOf(
            "auth/ui/Passcode.kt",
            """
            package dk.rohden.denz.auth.ui

            fun report(passcode: String) = println(passcode)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "auth/data/Failures.kt",
                """
                package dk.rohden.denz.auth.data

                fun report(failure: Exception) = failure.printStackTrace()
                """.trimIndent(),
            )

        assertThat(authLoggingViolations(scope)).hasSize(3)
    }

    @Test
    fun onlyTheForwarderOfMsalMessagesWithoutPersonalDataMayLog() {
        val forwarder =
            """
            package dk.rohden.denz.auth.data

            import android.util.Log

            fun configure() {
                Logger.getInstance().setEnablePII(false)
                Logger.getInstance().setExternalLogger { _, _, message, containsPii ->
                    if (forwardsMsalLog(BuildConfig.DEBUG, containsPii)) Log.e(LOG_TAG, message.orEmpty())
                }
            }
            """.trimIndent()

        assertThat(authLoggingViolations(scopeOf("auth/data/MsalAuthClient.kt", forwarder))).isEmpty()
        val leaking = "$forwarder\nfun leak(email: String) = Log.d(LOG_TAG, email)\n"
        assertThat(authLoggingViolations(scopeOf("auth/data/MsalAuthClient.kt", leaking))).hasSize(1)
    }

    @Test
    fun anInteractiveSignInWithoutTheLoginPromptIsCaught() {
        val source =
            """
            package dk.rohden.denz.auth.data

            fun parameters() =
                builder
                    .withPrompt(Prompt.LOGIN)
                    .build()
            """.trimIndent()

        assertThat(signInPromptViolations(scopeOf("auth/data/MsalAuthClient.kt", source))).isEmpty()
        val commentedOut = source.replace(".withPrompt", "// .withPrompt")
        assertThat(signInPromptViolations(scopeOf("auth/data/MsalAuthClient.kt", commentedOut))).hasSize(1)
    }

    @Test
    fun aStandInForSignInOutsideTheE2eSourcesIsCaught() {
        scopeOf(
            "src/e2e/kotlin/FakeAuthClient.kt",
            """
            package dk.rohden.denz.auth.data

            class FakeAuthClient : AuthClient
            """.trimIndent(),
        )
        scopeOf(
            "src/main/kotlin/Offline.kt",
            """
            package dk.rohden.denz.auth.data

            object OfflineApi : AccountApi
            """.trimIndent(),
        )
        scopeOf(
            "src/main/kotlin/Recorded.kt",
            """
            package dk.rohden.denz.sync.data

            class RecordedApi : SyncApi
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "src/main/kotlin/FakeSession.kt",
                """
                package dk.rohden.denz.auth.data

                class FakeSession
                """.trimIndent(),
            )

        val violations = fakeSignInViolations(scope)

        assertThat(violations).hasSize(3)
        assertThat(violations.joinToString()).contains("RecordedApi")
        assertThat(violations.joinToString()).doesNotContain("FakeAuthClient")
    }

    @Test
    fun syncedQueriesMustHideTombstonesOrNameIncludingDeleted() {
        scopeOf(
            "data/user/UserProfileEntity.kt",
            """
            package dk.rohden.denz.data.user

                @Entity(tableName = "user_profile")
            class UserProfileEntity
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "data/user/UserProfileDao.kt",
                """
                package dk.rohden.denz.data.user

                @Dao
                interface UserProfileDao {
                    @Query("SELECT * FROM user_profile")
                    suspend fun findProfiles(): List<UserProfileEntity>
                }
                """.trimIndent(),
            )

        assertThat(syncedQueryViolations(scope)).hasSize(1)
    }

    @Test
    fun onlyTablesOnTheNonSyncedListMayBeQueriedWithoutATombstoneFilter() {
        scopeOf(
            "sync/data/SyncStateEntity.kt",
            """
            package dk.rohden.denz.sync.data

            @Entity(tableName = "sync_state")
            class SyncStateEntity

            @Entity(tableName = "user_profile")
            class UserProfileEntity
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "sync/data/SyncStateDao.kt",
                """
                package dk.rohden.denz.sync.data

                @Dao
                interface SyncStateDao {
                    @Query("SELECT * FROM sync_state")
                    suspend fun find(): SyncStateEntity?

                    @Query("SELECT * FROM user_profile")
                    suspend fun profiles(): List<UserProfileEntity>
                }
                """.trimIndent(),
            )

        val violations = syncedQueryViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("profiles")
    }

    @Test
    fun hiltModulesOutsideDiAreCaught() {
        val scope =
            scopeOf(
                "home/data/HomeModule.kt",
                """
                package dk.rohden.denz.home.data

                @Module
                class HomeModule
                """.trimIndent(),
            )

        assertThat(hiltModuleLocationViolations(scope)).hasSize(1)
    }

    @Test
    fun entityConstructorFieldsNeedExplicitColumnInfoNames() {
        val scope =
            scopeOf(
                "data/user/ProfileEntity.kt",
                """
                package dk.rohden.denz.data.user

                @Entity
                data class ProfileEntity(
                    @ColumnInfo(name = "id") val id: String,
                    val displayName: String,
                )
                """.trimIndent(),
            )

        assertThat(entityColumnInfoViolations(scope)).hasSize(1)
    }

    @Test
    fun injectedViewModelsNeedTheHiltViewModelAnnotation() {
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                class HomeViewModel(private val repository: HomeRepository) : ViewModel() {
                    val uiState: StateFlow<Int> = state
                }
                """.trimIndent(),
            )

        assertThat(viewModelViolations(scope)).hasSize(1)
    }

    @Test
    fun unexpectedFileInTheRootPackageIsCaught() {
        val scope =
            scopeOf(
                "Helpers.kt",
                """
                package dk.rohden.denz

                class Helpers
                """.trimIndent(),
            )

        val violations = packageLayoutViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("Helpers.kt")
    }
}

class ArchitectureTimingRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun aTimingBoundOutsideATimingTestIsCaughtAndNamesTheTest() {
        val calls =
            listOf(
                "measureTime { work() }",
                "measureTimedValue { work() }",
                "kotlin.system.measureTimeMillis { work() }",
                "measureNanoTime { work() }",
                "System.nanoTime()",
                "TimeSource.Monotonic.markNow()",
            )
        calls.forEachIndexed { index, call ->
            scopeOf(
                "domain/gym/Slow${index}Test.kt",
                """
                package dk.rohden.denz.domain.gym

                fun run() = $call
                """.trimIndent(),
            )
        }
        val scope = scopeOf("domain/gym/OtherTest.kt", "package dk.rohden.denz.domain.gym")

        val violations = timingOutsideTimingTestViolations(scope).map { it.replace('\\', '/') }

        assertThat(violations).hasSize(calls.size)
        calls.indices.forEach { assertThat(violations.joinToString()).contains("/Slow${it}Test.kt") }
    }

    @Test
    fun aTimingTestMayMeasureElapsedTime() {
        val scope =
            scopeOf(
                "domain/gym/SolverTimingTest.kt",
                """
                package dk.rohden.denz.domain.gym

                fun run() = measureTime { work() }
                """.trimIndent(),
            )

        assertThat(timingOutsideTimingTestViolations(scope)).isEmpty()
    }

    @Test
    fun aClassWithoutTheTimingSuffixInATimingTestFileIsCaught() {
        val scope =
            scopeOf(
                "domain/gym/SolverTimingTest.kt",
                """
                package dk.rohden.denz.domain.gym

                class SolverTest {
                    fun run() = measureTime { work() }
                }
                """.trimIndent(),
            )

        val violations = timingOutsideTimingTestViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("SolverTimingTest.kt")
    }

    @Test
    fun aGuardAgainstAHungTestIsAllowed() {
        val scope =
            scopeOf(
                "domain/gym/SolverTest.kt",
                """
                package dk.rohden.denz.domain.gym

                // Not a measureTime bound.
                @Test(timeout = 5_000)
                fun finishes() = runBlocking { withTimeout(5_000) { work("measureTime") } }

                fun await(deadline: Long) = check(System.currentTimeMillis() < deadline)
                """.trimIndent(),
            )

        assertThat(timingOutsideTimingTestViolations(scope)).isEmpty()
    }
}

class ArchitectureSyncRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun usingTheSyncApiOutsideSyncDataAndDiIsCaught() {
        scopeOf(
            "sync/data/SyncTransfer.kt",
            """
            package dk.rohden.denz.sync.data

            import dk.rohden.denz.data.api.SyncApi
            """.trimIndent(),
        )
        scopeOf(
            "di/AuthModule.kt",
            """
            package dk.rohden.denz.di

            import dk.rohden.denz.data.api.SyncApi
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "profile/data/ProfileSync.kt",
                """
                package dk.rohden.denz.profile.data

                import dk.rohden.denz.data.api.SyncApi
                """.trimIndent(),
            )

        val violations = syncApiViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("ProfileSync.kt")
    }

    @Test
    fun usingTheDeletionApiOutsideAccountDataAndDiIsCaught() {
        scopeOf(
            "account/data/AccountDeletionWorker.kt",
            """
            package dk.rohden.denz.account.data

            import dk.rohden.denz.data.api.AccountDeletionApi
            """.trimIndent(),
        )
        scopeOf(
            "di/AuthModule.kt",
            """
            package dk.rohden.denz.di

            import dk.rohden.denz.account.data.AccountDeletionApiFactory
            """.trimIndent(),
        )
        scopeOf(
            "account/ui/AccountDeletionViewModel.kt",
            """
            package dk.rohden.denz.account.ui

            import dk.rohden.denz.data.api.AccountDeletionApi
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "sync/data/SyncEngine.kt",
                """
                package dk.rohden.denz.sync.data

                class SyncEngine(private val apis: AccountDeletionApiFactory)
                """.trimIndent(),
            )

        val violations = deletionApiViolations(scope)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).contains("AccountDeletionViewModel.kt")
        assertThat(violations.joinToString()).contains("SyncEngine.kt")
    }

    @Test
    fun theAccountDeletionMayUseAuthAndItsDataMayUseWorkManager() {
        scopeOf(
            "account/ui/AccountDeletionViewModel.kt",
            """
            package dk.rohden.denz.account.ui

            import dk.rohden.denz.auth.data.AccountRepository
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "account/data/AccountDeletionRepository.kt",
                """
                package dk.rohden.denz.account.data

                import androidx.work.WorkManager
                import dk.rohden.denz.auth.data.AccountLinkStore
                """.trimIndent(),
            )

        assertThat(accountBoundaryViolations(scope)).isEmpty()
        assertThat(workManagerViolations(scope)).isEmpty()
    }

    @Test
    fun theAccountDeletionScreenUsingWorkManagerOrAuthUiIsCaught() {
        val scope =
            scopeOf(
                "account/ui/AccountDeletionScreen.kt",
                """
                package dk.rohden.denz.account.ui

                import androidx.work.WorkManager
                import dk.rohden.denz.auth.ui.AccountSection
                """.trimIndent(),
            )

        assertThat(workManagerViolations(scope)).hasSize(1)
        assertThat(accountBoundaryViolations(scope)).hasSize(1)
        assertThat(layerDirectionViolations(scope)).hasSize(1)
    }

    @Test
    fun usingWorkManagerOutsideSyncDataIsCaught() {
        scopeOf(
            "sync/data/SyncScheduler.kt",
            """
            package dk.rohden.denz.sync.data

            import androidx.work.WorkManager
            """.trimIndent(),
        )
        scopeOf(
            "DenzApplication.kt",
            """
            package dk.rohden.denz

            import androidx.hilt.work.HiltWorkerFactory
            import androidx.work.Configuration
            """.trimIndent(),
        )
        scopeOf(
            "di/WorkModule.kt",
            """
            package dk.rohden.denz.di

            import androidx.work.Configuration
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "profile/ui/ProfileViewModel.kt",
                """
                package dk.rohden.denz.profile.ui

                val manager = androidx.work.WorkManager.getInstance(context)
                """.trimIndent(),
            )

        val violations = workManagerViolations(scope)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).contains("WorkModule.kt")
        assertThat(violations.joinToString()).contains("ProfileViewModel.kt")
    }

    @Test
    fun theRemindersMayUseWorkManagerAndTheRestOfTheNotificationsMayNot() {
        scopeOf(
            "notifications/reminders/ReminderWorker.kt",
            """
            package dk.rohden.denz.notifications.reminders

            import androidx.work.CoroutineWorker
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "notifications/NotificationPoster.kt",
                """
                package dk.rohden.denz.notifications

                import androidx.work.WorkManager
                """.trimIndent(),
            )

        val violations = workManagerViolations(scope)

        assertThat(violations).hasSize(1)
        assertThat(violations.single()).contains("NotificationPoster.kt")
    }

    @Test
    fun theApplicationUsingWorkManagerItselfIsCaught() {
        val scope =
            scopeOf(
                "DenzApplication.kt",
                """
                package dk.rohden.denz

                import androidx.work.Configuration
                import androidx.work.WorkManager
                """.trimIndent(),
            )

        assertThat(workManagerViolations(scope)).hasSize(1)
    }

    @Test
    fun rawSqlOnASyncedTableOutsideTheRowStoreIsCaught() {
        scopeOf(
            "data/sync/SyncRowStore.kt",
            """
            package dk.rohden.denz.data.sync

            fun reset(type: SyncEntityType) = "UPDATE `${'$'}{type.table}` SET synced_revision = 0"
            """.trimIndent(),
        )
        scopeOf(
            "data/user/UserProfileDao.kt",
            """
            package dk.rohden.denz.data.user

            @Query("SELECT COUNT(*) FROM user_profile WHERE deleted_at IS NULL")
            fun count(): Int
            """.trimIndent(),
        )
        scopeOf(
            "sync/data/Named.kt",
            """
            package dk.rohden.denz.sync.data

            fun reset() = database.execSQL("UPDATE user_preferences SET synced_revision = 0")
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "sync/data/ByType.kt",
                """
                package dk.rohden.denz.sync.data

                fun all(type: SyncEntityType) = database.query("SELECT * FROM `${'$'}{type.table}`")
                """.trimIndent(),
            )

        val violations = rawSqlViolations(scope)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).contains("Named.kt")
        assertThat(violations.joinToString()).contains("ByType.kt")
    }

    @Test
    fun syncPackagesImportingUiOrComposeIsCaught() {
        scopeOf(
            "data/sync/SyncRow.kt",
            """
            package dk.rohden.denz.data.sync

            import androidx.compose.runtime.Immutable
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "sync/data/SyncStatusRepository.kt",
                """
                package dk.rohden.denz.sync.data

                import dk.rohden.denz.sync.ui.SyncStatusLine
                """.trimIndent(),
            )

        assertThat(dataPurityViolations(scope)).hasSize(2)
    }

    @Test
    fun loggingInSyncIsCaught() {
        scopeOf(
            "sync/data/SyncEngine.kt",
            """
            package dk.rohden.denz.sync.data

            import android.util.Log

            fun report(token: String) = Log.d("sync", token)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "sync/ui/SyncErrorDetails.kt",
                """
                package dk.rohden.denz.sync.ui

                fun report(row: SyncRow) = println(row)
                """.trimIndent(),
            )

        assertThat(syncLoggingViolations(scope)).hasSize(2)
    }
}

class ArchitectureMasterDataRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun aNameBasedIdOutsideDefaultIdsIsCaught() {
        val scope =
            scopeOf(
                "data/masterdata/OwnIds.kt",
                """
                package dk.rohden.denz.data.masterdata

                fun idOf(key: String) = UUID.nameUUIDFromBytes(key.toByteArray()).toString()
                """.trimIndent(),
            )

        assertThat(nameBasedUuidViolations(scope).single()).contains("OwnIds.kt")
    }

    @Test
    fun defaultIdsItselfMayHashNames() {
        val scope =
            scopeOf(
                "data/sync/DefaultIds.kt",
                """
                package dk.rohden.denz.data.sync

                val digest = MessageDigest.getInstance("SHA-1")
                """.trimIndent(),
            )

        assertThat(nameBasedUuidViolations(scope)).isEmpty()
    }

    @Test
    fun defaultIdsUsedOutsideDefaultContentIsCaught() {
        val scope =
            scopeOf(
                "exercises/ui/OwnDefault.kt",
                """
                package dk.rohden.denz.exercises.ui

                val id = DefaultIds.of("exercise", "exercise.crunch")
                """.trimIndent(),
            )

        assertThat(defaultIdsCallerViolations(scope).single()).contains("OwnDefault.kt")
    }

    @Test
    fun machineNotesMayUseDefaultIds() {
        val scope =
            scopeOf(
                "data/workout/MachineNoteRepository.kt",
                """
                package dk.rohden.denz.data.workout

                val id = DefaultIds.derived("machine_setting_note", "exercise", "gym")
                """.trimIndent(),
            )

        assertThat(defaultIdsCallerViolations(scope)).isEmpty()
    }

    @Test
    fun defaultContentMayUseDefaultIds() {
        val scope =
            scopeOf(
                "portable/data/DefaultContentImporter.kt",
                """
                package dk.rohden.denz.portable.data

                val id = DefaultIds.of("exercise", "exercise.crunch")
                """.trimIndent(),
            )

        assertThat(defaultIdsCallerViolations(scope)).isEmpty()
    }

    @Test
    fun readingAMovementToBuildANameElsewhereIsCaught() {
        scopeOf(
            "exercises/ui/ExerciseIndex.kt",
            """
            package dk.rohden.denz.exercises.ui

            fun key(exercise: Exercise) = exercise.movement
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "home/ui/HomeViewModel.kt",
                """
                package dk.rohden.denz.home.ui

                fun title(exercise: Exercise, equipment: String) = equipment + exercise.movement
                """.trimIndent(),
            )

        assertThat(movementViolations(scope).single()).contains("HomeViewModel.kt")
    }

    @Test
    fun aMultiLineQueryIsCheckedForTombstonesAndIsNotRawSql() {
        scopeOf(
            "data/masterdata/ExerciseEntity.kt",
            """
            package dk.rohden.denz.data.masterdata

            @Entity(tableName = "exercise")
            data class ExerciseEntity(@ColumnInfo(name = "id") val id: String)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "data/masterdata/ExerciseDao.kt",
                """
                package dk.rohden.denz.data.masterdata

                @Query(
                    ~~~
                    SELECT * FROM exercise
                    ~~~,
                )
                fun observeAll(): Flow<List<ExerciseEntity>>
                """.trimIndent().replace("~~~", "\"\"\""),
            )

        assertThat(syncedQueryViolations(scope).single()).contains("observeAll")
        assertThat(rawSqlViolations(scope)).isEmpty()
    }
}

class ArchitecturePortableRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun androidInTheFileFormatIsCaught() {
        val scope =
            scopeOf(
                "domain/portable/UriCheck.kt",
                """
                package dk.rohden.denz.domain.portable

                import android.net.Uri
                """.trimIndent(),
            )

        assertThat(domainPurityViolations(scope).single()).contains("UriCheck.kt")
    }

    @Test
    fun aSecondJsonConfigurationForDenzFilesIsCaught() {
        scopeOf(
            "domain/portable/PortableJson.kt",
            """
            package dk.rohden.denz.domain.portable

            val strict = Json { }
            """.trimIndent(),
        )
        scopeOf(
            "portable/data/Lenient.kt",
            """
            package dk.rohden.denz.portable.data

            val lenient = Json { isLenient = true }
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "domain/portable/Defaults.kt",
                """
                package dk.rohden.denz.domain.portable

                fun read(text: String) = Json.decodeFromString<PortableFileV3>(text)
                """.trimIndent(),
            )

        val violations = portableJsonViolations(scope)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).doesNotContain("PortableJson.kt")
    }

    @Test
    fun aFileMadeOutsideTheFileStoresIsCaught() {
        scopeOf(
            "portable/data/ImportCache.kt",
            """
            package dk.rohden.denz.portable.data

            fun file(name: String) = File(directory, name)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "portable/data/PortableReader.kt",
                """
                package dk.rohden.denz.portable.data

                fun file(path: String) = File(path)
                """.trimIndent(),
            )

        assertThat(portableFileViolations(scope).single()).contains("PortableReader.kt")
    }

    @Test
    fun aContentStreamOpenedOutsideTheReaderIsCaught() {
        scopeOf(
            "portable/data/PortableReader.kt",
            """
            package dk.rohden.denz.portable.data

            fun read(uri: Uri) = resolver.openInputStream(uri)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "profile/data/Avatar.kt",
                """
                package dk.rohden.denz.profile.data

                fun read(uri: Uri) = resolver.openInputStream(uri)
                """.trimIndent(),
            )

        assertThat(streamOpeningViolations(scope).single()).contains("Avatar.kt")
    }

    @Test
    fun onlyTheShareTargetOfTheE2eSourcesMayOpenAContentStreamToo() {
        val source =
            """
            package dk.rohden.denz.portable.data

            fun copy(uri: Uri) = resolver.openInputStream(uri)
            """.trimIndent()
        val directory = "kotlin/dk/rohden/denz/portable/data"
        scopeOf("src/e2e/$directory/SaveToDeviceActivity.kt", source)
        scopeOf("src/e2e/$directory/OtherActivity.kt", source)
        val scope = scopeOf("src/main/$directory/SaveToDeviceActivity.kt", source)

        val violations = streamOpeningViolations(scope).map { it.replace('\\', '/') }
        assertThat(violations).hasSize(2)
        assertThat(violations.single { "/src/e2e/" in it }).contains("OtherActivity.kt")
        assertThat(violations.single { "/src/main/" in it }).contains("SaveToDeviceActivity.kt")
    }

    @Test
    fun loggingWhereDenzFilesAreHandledIsCaught() {
        scopeOf(
            "domain/portable/PreScanner.kt",
            """
            package dk.rohden.denz.domain.portable

            fun report(text: String) = println(text)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "portable/ui/ImportViewModel.kt",
                """
                package dk.rohden.denz.portable.ui

                import android.util.Log
                """.trimIndent(),
            )

        assertThat(loggingViolations(scope)).hasSize(2)
    }

    @Test
    fun untypedAndPolymorphicValuesInFileDtosAreCaught() {
        scopeOf(
            "domain/portable/Extra.kt",
            """
            package dk.rohden.denz.domain.portable

            @Serializable
            data class ExtraV1(val extra: JsonElement)
            """.trimIndent(),
        )
        scopeOf(
            "domain/portable/Unit.kt",
            """
            package dk.rohden.denz.domain.portable

            @Serializable
            sealed interface UnitV1
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "domain/portable/Plain.kt",
                """
                package dk.rohden.denz.domain.portable

                @Serializable
                data class PlainV1(val name: String)
                """.trimIndent(),
            )

        val violations = portableDtoViolations(scope)

        assertThat(violations).hasSize(2)
        assertThat(violations.joinToString()).doesNotContain("Plain.kt")
    }
}

class ArchitectureGymRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun aLibraryInTheGymRulesIsCaught() {
        scopeOf(
            "domain/gym/Resolver.kt",
            """
            package dk.rohden.denz.domain.gym

            import dk.rohden.denz.domain.units.WeightUnit
            import java.time.Instant
            import kotlin.math.abs
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "domain/gym/Streams.kt",
                """
                package dk.rohden.denz.domain.gym

                import kotlinx.coroutines.flow.Flow
                """.trimIndent(),
            )

        assertThat(gymDomainViolations(scope).single()).contains("Streams.kt")
    }

    @Test
    fun theGymDataMayDeriveIds() {
        val scope =
            scopeOf(
                "data/gym/GymUnitHandler.kt",
                """
                package dk.rohden.denz.data.gym

                val id = DefaultIds.derived("gym_plate", "gym", "2500")
                """.trimIndent(),
            )

        assertThat(defaultIdsCallerViolations(scope)).isEmpty()
    }

    @Test
    fun removingAGymsChildRowOnItsOwnIsCaught() {
        scopeOf(
            "data/gym/GymDao.kt",
            """
            package dk.rohden.denz.data.gym

            @Query("SELECT * FROM gym_plate WHERE deleted_at IS NULL")
            fun plates(): List<GymPlateEntity>
            """.trimIndent(),
        )
        scopeOf(
            "data/gym/Deleting.kt",
            """
            package dk.rohden.denz.data.gym

            @Query("DELETE FROM gym_plate WHERE id = :id")
            suspend fun remove(id: String)
            """.trimIndent(),
        )
        scopeOf(
            "data/gym/Tombstoning.kt",
            """
            package dk.rohden.denz.data.gym

            @Query("UPDATE gym_equipment SET deleted_at = :now WHERE id = :id")
            suspend fun remove(id: String, now: Long)
            """.trimIndent(),
        )
        val scope =
            scopeOf(
                "data/gym/Annotated.kt",
                """
                package dk.rohden.denz.data.gym

                @Delete
                suspend fun remove(row: GymEquipmentEntity)
                """.trimIndent(),
            )

        val violations = gymChildDeletionViolations(scope)

        assertThat(violations).hasSize(3)
        assertThat(violations.joinToString()).doesNotContain("GymDao.kt")
    }
}

class ArchitectureProgramRulesTest : ArchitectureRulesTestSupport() {
    @Test
    fun aLibraryInThePlanRulesIsCaught() {
        val scope =
            scopeOf(
                "domain/program/PlanRules.kt",
                """
                package dk.rohden.denz.domain.program

                import kotlinx.coroutines.flow.Flow
                """.trimIndent(),
            )

        assertThat(programDomainViolations(scope).single()).contains("PlanRules.kt")
    }

    @Test
    fun aBodyMapRuleThatImportsAnythingButKotlinOrReadsTheClockIsCaught() {
        val scope =
            scopeOf(
                "domain/bodymap/Levels.kt",
                """
                package dk.rohden.denz.domain.bodymap

                import java.util.Locale
                """.trimIndent(),
            )

        assertThat(bodyMapViolations(scope).single()).contains("Levels.kt")
    }

    @Test
    fun aHomeMappingThatReadsTheClockIsCaught() {
        val scope =
            scopeOf(
                "home/ui/TargetMuscles.kt",
                """
                package dk.rohden.denz.home.ui

                val now = java.time.LocalDate.now()
                """.trimIndent(),
            )

        assertThat(bodyMapViolations(scope).single()).contains("TargetMuscles.kt")
    }

    @Test
    fun writingAProgramTableOutsideThePlanWriterIsCaught() {
        val scope =
            scopeOf(
                "data/program/ProgramRepository.kt",
                """
                package dk.rohden.denz.data.program

                suspend fun rename(database: DenzDatabase, program: ProgramEntity) =
                    database.programDao().update(program)
                """.trimIndent(),
            )

        assertThat(programWriteViolations(scope).single()).contains("ProgramRepository.kt")
    }

    @Test
    fun thePlanWriterMayWriteProgramTables() {
        val scope =
            scopeOf(
                "data/program/PlanWriter.kt",
                """
                package dk.rohden.denz.data.program

                suspend fun add(database: DenzDatabase, days: List<ProgramDayEntity>) =
                    database.planDao().insertDays(days)
                """.trimIndent(),
            )

        assertThat(programWriteViolations(scope)).isEmpty()
    }

    @Test
    fun loggingInTheProgramScreensIsCaught() {
        val scope =
            scopeOf(
                "programs/ui/ProgramScreen.kt",
                """
                package dk.rohden.denz.programs.ui

                fun report(name: String) = println(name)
                """.trimIndent(),
            )

        assertThat(loggingViolations(scope)).hasSize(1)
    }
}

class ArchitectureTimerRulesTest : ArchitectureRulesTestSupport() {
    private fun violationsOf(body: String) =
        timerDomainViolations(
            scopeOf(
                "domain/timer/Rules.kt",
                """
                |package dk.rohden.denz.domain.timer
                |
                |$body
                """.trimMargin(),
            ),
        )

    @Test
    fun anImportOutsideDomainIsCaught() {
        assertThat(violationsOf("import android.os.SystemClock")).hasSize(1)
    }

    @Test
    fun readingTheTimeIsCaught() {
        assertThat(violationsOf("fun now() = java.time.Instant.now()")).hasSize(1)
    }

    @Test
    fun domainAndJavaTimeImportsAreAllowed() {
        assertThat(
            violationsOf("import java.time.Instant\nimport dk.rohden.denz.domain.workout.WorkoutEvent"),
        ).isEmpty()
    }
}

class ArchitectureNotificationRulesTest : ArchitectureRulesTestSupport() {
    private fun scope(vararg files: Pair<String, String>): KoScope =
        files
            .map { (path, body) ->
                val packageName = path.substringBeforeLast('/').replace('/', '.')
                val source =
                    buildString {
                        appendLine("package dk.rohden.denz.$packageName")
                        appendLine()
                        appendLine(body)
                    }
                scopeOf("$path.kt", source)
            }.last()

    private fun List<String>.files() = map { it.substringBefore(".kt:").substringAfterLast("junit").replace('\\', '/') }

    private fun assertCaught(
        violations: List<String>,
        vararg files: String,
    ) {
        assertThat(violations).hasSize(files.size)
        files.forEach { file -> assertThat(violations.files().any { it.endsWith(file) }, name = file).isTrue() }
    }

    @Test
    fun aScreenThatReachesTheNotificationManagerOrTheAlarmManagerIsCaught() {
        val made =
            scope(
                "home/ui/Card" to "val manager = NotificationManagerCompat.from(context)",
                "home/ui/Hero" to "val manager = context.getSystemService(NotificationManager::class.java)",
                "home/ui/Timer" to "val alarms = context.getSystemService(AlarmManager::class.java)",
                "notifications/Poster" to "val manager = NotificationManagerCompat.from(context)",
                "data/timer/Alarm" to "val alarms = context.getSystemService(AlarmManager::class.java)",
            )

        assertCaught(notificationApiViolations(made), "home/ui/Card", "home/ui/Hero", "home/ui/Timer")
    }

    @Test
    fun anInAppCardThatPostsIsCaught() {
        val post = "fun show(poster: NotificationPoster) = Unit"
        val made =
            scope(
                "home/ui/Card" to post,
                "notifications/reminders/Renderer" to post,
                "data/timer/Receiver" to post,
                "data/body/Worker" to post,
            )

        assertCaught(notificationPosterViolations(made), "home/ui/Card")
    }

    @Test
    fun aPendingIntentMadeElsewhereIsCaught() {
        val made =
            scope(
                "notifications/Renderer" to "fun tap() = PendingIntent.getBroadcast(context, 0, intent, 0)",
                "notifications/DenzPendingIntents" to "fun tap() = PendingIntent.getActivity(context, 0, intent, 0)",
            )

        assertCaught(pendingIntentViolations(made), "notifications/Renderer")
    }

    @Test
    fun reminderAndCardRulesThatReadTheTimeOrUseAndroidAreCaught() {
        val made =
            scope(
                "notifications/reminders/ReminderRules" to "fun now() = java.time.Instant.now()",
                "notifications/pinned/PinnedCardRules" to "import android.app.Notification",
                "notifications/Scheduler" to "fun now() = java.time.Instant.now()",
            )

        assertCaught(
            notificationRuleViolations(made),
            "notifications/reminders/ReminderRules",
            "notifications/pinned/PinnedCardRules",
        )
    }

    @Test
    fun loggingInNotificationCodeIsCaught() {
        val logged = "fun show(title: String) = println(title)"
        val made = scope("notifications/Renderer" to logged, "notifications/pinned/Card" to logged)

        assertCaught(loggingViolations(made), "notifications/Renderer", "notifications/pinned/Card")
    }

    @Test
    fun theNotificationPackagesAreAllowedAndTheirPermissionHelperIsShared() {
        val made =
            scope(
                "notifications/pinned/Card" to "",
                "notifications/Poster" to "",
                "settings/ui/Section" to "import dk.rohden.denz.notifications.ui.Requester",
            )

        assertThat(packageLayoutViolations(made)).isEmpty()
        assertThat(layerDirectionViolations(made)).isEmpty()
    }
}

class ArchitectureRecordRulesTest : ArchitectureRulesTestSupport() {
    private var samples = 0

    /** A scope that holds this sample only. */
    private fun scope(
        packageName: String,
        body: String,
    ): KoScope {
        folder.root.deleteRecursively()
        val path = "${packageName.replace('.', '/')}/Sample${samples++}.kt"
        return scopeOf(path, listOf("package dk.rohden.denz.$packageName", body).joinToString(System.lineSeparator()))
    }

    @Test
    fun aLibraryOrTheClockInThePureRecordRulesIsCaught() {
        listOf("domain.records", "domain.comparison").forEach { packageName ->
            listOf(
                "import androidx.compose.runtime.Immutable",
                "import dk.rohden.denz.data.db.DenzDatabase",
                "import java.io.File",
                "val now = Instant.now()",
                "val today = LocalDate.now()",
                "val zone = ZoneId.systemDefault()",
            ).forEach { body ->
                assertThat(recordDomainViolations(scope(packageName, body))).hasSize(1)
            }
            val allowed =
                """
                import java.time.Instant
                import dk.rohden.denz.domain.workout.Workout
                """.trimIndent()
            assertThat(recordDomainViolations(scope(packageName, allowed))).isEmpty()
        }
    }

    @Test
    fun roomInTheRecordAndSummaryScreensIsCaught() {
        listOf("records.ui", "summary.ui").forEach { packageName ->
            val sample = scope(packageName, "import dk.rohden.denz.data.records.RecordDao")

            assertThat(uiStorageViolations(sample)).hasSize(1)
        }
    }

    @Test
    fun aStoredRecordIsCaught() {
        listOf("data.records", "domain.records").forEach { packageName ->
            val sample = scope(packageName, "@Entity\nclass StoredRecord(val id: String)")

            assertThat(recordEntityViolations(sample)).hasSize(1)
        }
    }

    @Test
    fun aSyncedRecordTypeIsCaught() {
        val types = listOf("personal_record", "pb", "recovery_log").map { SyncEntityType(it, false, emptyList()) }

        assertThat(recordSyncViolations(types)).hasSize(2)
    }

    @Test
    fun onlyTheWorkoutAndSummaryScreensUseTheRecordScreensParts() {
        val body = "import dk.rohden.denz.records.ui.RecordsDetailContent"

        assertThat(layerDirectionViolations(scope("workout.ui", body))).isEmpty()
        assertThat(layerDirectionViolations(scope("summary.ui", body))).isEmpty()
        assertThat(layerDirectionViolations(scope("logdetail.ui", body))).hasSize(1)
    }

    @Test
    fun loggingInTheRecordAndSummaryPackagesIsCaught() {
        listOf("domain.records", "data.records", "data.summary", "records.ui", "summary.ui").forEach { packageName ->
            val sample = scope(packageName, "fun show(record: String) = println(record)")

            assertThat(loggingViolations(sample)).hasSize(1)
        }
    }

    @Test
    fun theRecordAndSummaryPackagesAreAllowed() {
        listOf("domain.records", "domain.comparison", "data.records", "data.summary", "records.ui", "summary.ui")
            .forEach { assertThat(packageLayoutViolations(scope(it, "class Sample"))).isEmpty() }
    }
}

class ArchitectureProgressRulesTest : ArchitectureRulesTestSupport() {
    private fun domain(body: String) =
        progressDomainViolations(
            scopeOf("domain/progress/Rules.kt", "package dk.rohden.denz.domain.progress\n\n$body"),
        )

    private fun data(body: String) =
        progressDataViolations(
            scopeOf("data/progress/Reads.kt", "package dk.rohden.denz.data.progress\n\n$body"),
        )

    @Test
    fun aProgressRuleThatReadsTheClockOrUsesAndroidIsCaught() {
        assertThat(domain("val now = java.time.LocalDate.now()").single()).contains("Rules.kt")
        assertThat(domain("import android.content.Context").single()).contains("Rules.kt")
        assertThat(domain("import java.time.LocalDate\n\nval day: LocalDate? = null")).isEmpty()
    }

    @Test
    fun loggingOnTheProgressViewIsCaught() {
        val file = "package dk.rohden.denz.progress.ui\n\nfun show(name: String) = println(name)"

        assertThat(loggingViolations(scopeOf("progress/ui/Shows.kt", file)).single()).contains("Shows.kt")
    }

    @Test
    fun progressDataThatWritesStoresOrSyncsIsCaught() {
        listOf(
            "suspend fun save(dao: WorkoutDao, log: WorkoutLogEntity) = dao.update(log)",
            "@Entity(tableName = \"progress_total\") class Total",
            "@Query(\"DELETE FROM workout_set\") fun clear()",
            "val synced = SyncEntityType(\"progress\", false, emptyList())",
        ).forEach { assertThat(data(it).single()).contains("Reads.kt") }
        assertThat(data("@Query(\"SELECT id FROM workout_log\") fun ids(): List<String>")).isEmpty()
    }

    @Test
    fun aNotificationFromProgressCodeIsCaught() {
        val packages = listOf("domain.progress", "data.progress", "progress.ui")
        packages.forEach { name ->
            val path = "${name.replace('.', '/')}/Celebrate.kt"
            val file = "package dk.rohden.denz.$name\n\nfun post(manager: NotificationManagerCompat) = Unit"

            assertThat(progressNotificationViolations(scopeOf(path, file)).single()).contains("Celebrate.kt")
            folder.root.resolve(path).delete()
        }
        val other = "package dk.rohden.denz.notifications\n\nfun post(manager: NotificationManagerCompat) = Unit"
        assertThat(progressNotificationViolations(scopeOf("notifications/Post.kt", other))).isEmpty()
    }

    @Test
    fun vicoOutsideTheChartPackageIsCaught() {
        val import = "import com.patrykandpatrick.vico.compose.cartesian.CartesianChartHost"

        assertThat(
            chartLibraryViolations(scopeOf("progress/ui/Trend.kt", "package dk.rohden.denz.progress.ui\n\n$import"))
                .single(),
        ).contains("Trend.kt")
        folder.root.resolve("progress/ui/Trend.kt").delete()
        val chart = "package dk.rohden.denz.designsystem.chart\n\n$import"
        assertThat(chartLibraryViolations(scopeOf("designsystem/chart/Line.kt", chart))).isEmpty()
    }
}
