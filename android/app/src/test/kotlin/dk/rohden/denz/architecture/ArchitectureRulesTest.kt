package dk.rohden.denz.architecture

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import com.lemonappdev.konsist.api.Konsist
import com.lemonappdev.konsist.api.container.KoScope
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ArchitectureRulesTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun scopeOf(
        relativePath: String,
        source: String,
    ): KoScope {
        val file = folder.root.resolve(relativePath)
        file.parentFile?.mkdirs()
        file.writeText(source)
        return Konsist.scopeFromExternalDirectory(folder.root.path)
    }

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
