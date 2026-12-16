package dk.rohden.denz.architecture

import com.lemonappdev.konsist.api.container.KoScope
import com.lemonappdev.konsist.api.declaration.KoClassDeclaration
import com.lemonappdev.konsist.api.declaration.KoFileDeclaration
import com.lemonappdev.konsist.api.declaration.KoPropertyDeclaration

private const val ROOT_PACKAGE = "dk.rohden.denz"
private const val DESIGNSYSTEM_PACKAGE = "$ROOT_PACKAGE.designsystem"
private const val THEME_PACKAGE = "$DESIGNSYSTEM_PACKAGE.theme"
private const val DOMAIN_PACKAGE = "$ROOT_PACKAGE.domain"

private const val ICON_REGISTRY_FILE = "DenzIcons"

private val drawableReference = Regex("""\bR\.drawable\.""")
private val rootPackageFiles = setOf("DenzApplication", "MainActivity", "StrictModeSetup", "StrictModeClassification")
private val allowedSubPackage =
    Regex("""^$ROOT_PACKAGE\.((navigation|designsystem)(\.\w+)*|domain(\.\w+)+|[a-z]+\.(ui|data)(\.\w+)*)$""")
private val featurePackage =
    Regex("""^$ROOT_PACKAGE\.(?!navigation\.|designsystem\.|domain\.)([a-z]+)\.(ui|data)(\.|$)""")
private val uiPackage = Regex("""^$ROOT_PACKAGE\.[a-z]+\.ui(\.|$)""")
private val dataPackage = Regex("""^$ROOT_PACKAGE\.[a-z]+\.data(\.|$)""")

private val userFacingLiteral = Regex("""\bText\(\s*(text\s*=\s*)?"|\b(contentDescription|label)\s*=\s*"""")
private val dynamicColourCall = Regex("""\bdynamic(Light|Dark)ColorScheme\s*\(""")
private val colourLiteral = Regex("""\bColor\(\s*0[xX]|\bColor\.(parseColor|rgb|argb)\b""")
private val experimentalMaterialOptIn = Regex("""@(file:)?OptIn\([^)]*Experimental(Material|Material3\w*)Api""")
private val blockingCall = Regex("""\brunBlocking\b|\bDispatchers\.IO\b""")
private val inferredStateFlow = Regex("""=[^=]*\.(asStateFlow|stateIn)\(""")
private val inferredMutableFlow = Regex("""=\s*Mutable\w*(<[^(]*>)?\(""")

private val KoFileDeclaration.packageName: String get() = packagee?.name.orEmpty()

private val KoClassDeclaration.packageName: String get() = packagee?.name.orEmpty()

fun packageLayoutViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.hasAllowedPackage() }
        .map { "${it.path}: expected navigation, designsystem, domain.* or <feature>.ui/.data under $ROOT_PACKAGE" }

private fun KoFileDeclaration.hasAllowedPackage(): Boolean =
    if (packageName == ROOT_PACKAGE) name in rootPackageFiles else allowedSubPackage.matches(packageName)

fun domainPurityViolations(scope: KoScope): List<String> =
    scope.files
        .filter { it.packageName.startsWith(DOMAIN_PACKAGE) }
        .filter { file -> file.imports.any { isForbiddenInDomain(it.name) } }
        .map { "${it.path}: domain must not depend on Android, AndroidX, Compose or app packages outside domain" }

private fun isForbiddenInDomain(import: String): Boolean =
    import.startsWith("android.") ||
        import.startsWith("androidx.") ||
        (import.startsWith("$ROOT_PACKAGE.") && !import.startsWith("$DOMAIN_PACKAGE."))

fun layerDirectionViolations(scope: KoScope): List<String> =
    scope.files.flatMap { file ->
        val imports = file.imports.map { it.name }
        val ownFeature = featurePackage.find(file.packageName)?.groupValues?.get(1)
        val importedUiFeatures =
            imports
                .mapNotNull { featurePackage.find(it)?.groupValues }
                .filter { it[2] == "ui" }
                .map { it[1] }
        buildList {
            if (file.packageName.startsWith(DESIGNSYSTEM_PACKAGE) && imports.any(featurePackage::containsMatchIn)) {
                add("designsystem must not depend on a feature package")
            }
            if (dataPackage.containsMatchIn(file.packageName) && importedUiFeatures.isNotEmpty()) {
                add("a feature data package must not import a ui package")
            }
            if (ownFeature != null && importedUiFeatures.any { it != ownFeature }) {
                add("a feature must not import another feature's ui")
            }
        }.map { "${file.path}: $it" }
    }

fun viewModelViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.name.endsWith("ViewModel") }
        .flatMap { viewModel ->
            buildList {
                if (!uiPackage.containsMatchIn(viewModel.packageName)) add("must live in a ui package")
                if (!viewModel.hasParentWithName("ViewModel")) add("must extend the AndroidX ViewModel")
                if (!viewModel.exposesPublicStateFlowNamedUiState()) add("must expose a public StateFlow named uiState")
                if (viewModel.exposesPublicMutableFlow()) add("must not expose public mutable flows")
            }.map { "${viewModel.location}: ${viewModel.name} $it" }
        }

private fun KoClassDeclaration.exposesPublicStateFlowNamedUiState(): Boolean =
    properties().any { it.hasPublicOrDefaultModifier && it.name == "uiState" && it.isStateFlow() }

private fun KoClassDeclaration.exposesPublicMutableFlow(): Boolean =
    properties().any { it.hasPublicOrDefaultModifier && it.isMutableFlow() }

private fun KoPropertyDeclaration.isMutableFlow(): Boolean =
    type?.let { it.name.startsWith("Mutable") } ?: inferredMutableFlow.containsMatchIn(text)

private fun KoPropertyDeclaration.isStateFlow(): Boolean =
    type?.let { it.name.startsWith("StateFlow<") } ?: inferredStateFlow.containsMatchIn(text)

fun uiStateViolations(scope: KoScope): List<String> =
    scope
        .classes(includeNested = true)
        .filter { it.name.endsWith("UiState") }
        .filter { uiState ->
            !uiState.hasDataModifier ||
                uiState.primaryConstructor
                    ?.parameters
                    .orEmpty()
                    .any { it.isVar } ||
                uiState.properties().any { it.isVar }
        }.map { "${it.location}: ${it.name} must be a data class with only val properties" }

fun blockingIoInUiViolations(scope: KoScope): List<String> =
    scope.files
        .filter { uiPackage.containsMatchIn(it.packageName) }
        .filter { file -> blockingCall.containsMatchIn(file.text) || file.imports.any { isForbiddenInUi(it.name) } }
        .map { "${it.path}: blocking or I/O work is forbidden in ui packages" }

private fun isForbiddenInUi(import: String): Boolean =
    import == "java.io.File" || import.startsWith("java.net.") || import.startsWith("androidx.room.")

fun dynamicColourViolations(scope: KoScope): List<String> =
    scope.files
        .filter { dynamicColourCall.containsMatchIn(it.text) }
        .map { "${it.path}: dynamic colour is disabled, use the brand colour scheme" }

fun colourLiteralViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName.startsWith(THEME_PACKAGE) }
        .filter { colourLiteral.containsMatchIn(it.text) }
        .map { "${it.path}: colour literal outside the designsystem theme, use a theme colour" }

fun materialIconsViolations(scope: KoScope): List<String> =
    scope.files
        .filter { file -> file.imports.any { it.name.startsWith("androidx.compose.material.icons") } }
        .map { "${it.path}: material-icons packages are forbidden, use DenzIcons drawables" }

fun drawableReferenceViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.name == ICON_REGISTRY_FILE }
        .filter { drawableReference.containsMatchIn(it.text) }
        .map { "${it.path}: drawables are only referenced from the icon registry, use DenzIcons" }

fun experimentalOptInViolations(scope: KoScope): List<String> =
    scope.files
        .filterNot { it.packageName.startsWith(DESIGNSYSTEM_PACKAGE) }
        .filter { experimentalMaterialOptIn.containsMatchIn(it.text) }
        .map { "${it.path}: experimental Material 3 opt-in is only allowed in designsystem" }

fun hardCodedTextViolations(scope: KoScope): List<String> =
    scope
        .functions(includeNested = true, includeLocal = true)
        .filterNot { it.hasAnnotationWithName("Preview") }
        .filter { userFacingLiteral.containsMatchIn(it.text) }
        .map { "${it.location}: user-facing text literal in ${it.name}, use a string resource" }
        .distinct()
