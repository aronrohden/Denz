import com.android.build.api.artifact.ScopedArtifact
import com.android.build.api.artifact.SingleArtifact
import com.android.build.api.variant.HasUnitTestBuilder
import com.android.build.api.variant.ScopedArtifacts
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.openapitools.generator.gradle.plugin.tasks.GenerateTask
import java.net.URLEncoder
import java.util.Properties
import java.util.zip.ZipFile

abstract class CheckComposeStabilityTask : DefaultTask() {
    @get:InputDirectory
    abstract val reports: DirectoryProperty

    @get:InputFile
    abstract val baseline: RegularFileProperty

    @TaskAction
    fun check() {
        val classes = reportFile("-classes.txt").readLines()
        val composables = reportFile("-composables.txt").readLines()
        val violations = mutableListOf<String>()

        classes
            .mapNotNull { classStability.matchEntire(it)?.destructured }
            .filter { (stability, name) -> name.endsWith("UiState") && stability != "stable" }
            .forEach { (stability, name) -> violations += "$name is not stable (reported as $stability)" }

        var designSystemComposable: String? = null
        for (line in composables) {
            composableHeader.find(line)?.let { header ->
                designSystemComposable = header.groupValues[1].takeIf { it.startsWith("dk.rohden.denz.designsystem.") }
            }
            val composable = designSystemComposable ?: continue
            parameter.matchEntire(line)?.destructured?.let { (stability, name) ->
                if (stability == "unstable") violations += "$composable has the unstable parameter $name"
            }
        }

        val nonSkippable = nonSkippableNamedComposables()
        val allowed = baselineNonSkippableComposables()
        if (nonSkippable > allowed) {
            violations += "$nonSkippable non-skippable composables, the baseline allows $allowed"
        }

        check(violations.isEmpty()) { "Compose stability regressed:\n" + violations.joinToString("\n") { "  $it" } }
    }

    private fun baselineNonSkippableComposables(): Int {
        val properties =
            Properties().apply {
                baseline
                    .get()
                    .asFile
                    .reader()
                    .use(::load)
            }
        val value = properties.getProperty("nonSkippableComposables")
        return checkNotNull(value) { "${baseline.get().asFile} must define nonSkippableComposables" }.toInt()
    }

    private fun nonSkippableNamedComposables(): Int =
        reportFile("-composables.csv").readLines().drop(1).map { it.split(",") }.count { columns ->
            columns[COMPOSABLE] == "1" &&
                columns[RESTARTABLE] == "1" &&
                columns[SKIPPABLE] == "0" &&
                columns[LAMBDA] == "0"
        }

    private fun reportFile(suffix: String): File =
        reports
            .get()
            .asFile
            .listFiles { file -> file.name.endsWith(suffix) }
            .orEmpty()
            .single()

    private companion object {
        val classStability = Regex("""(stable|unstable|runtime) class (\S+) \{""")
        val composableHeader = Regex("""fun ([\w.]+)\($""")
        val parameter = Regex("""  (stable|unstable|unused)? ?(\w+): .*""")
        const val COMPOSABLE = 2
        const val SKIPPABLE = 3
        const val RESTARTABLE = 4
        const val LAMBDA = 7
    }
}

abstract class WriteRuntimeDependenciesTask : DefaultTask() {
    @get:Input
    abstract val coordinates: SetProperty<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun write() {
        output.get().asFile.writeText(coordinates.get().sorted().joinToString(separator = "\n", postfix = "\n"))
    }
}

abstract class GenerateMsalConfigTask : DefaultTask() {
    @get:Input
    abstract val clientId: Property<String>

    @get:Input
    abstract val tenantId: Property<String>

    @get:Input
    abstract val tenantSubdomain: Property<String>

    @get:Input
    abstract val packageName: Property<String>

    @get:Input
    abstract val signatureHash: Property<String>

    @get:OutputDirectory
    abstract val output: DirectoryProperty

    @TaskAction
    fun generate() {
        val redirectUri = "msauth://${packageName.get()}/${URLEncoder.encode(signatureHash.get(), Charsets.UTF_8)}"
        val raw =
            output
                .get()
                .asFile
                .resolve("raw")
                .apply { mkdirs() }
        raw.resolve("msal_config.json").writeText(
            """
            {
              "client_id": "${clientId.get()}",
              "redirect_uri": "$redirectUri",
              "account_mode": "SINGLE",
              "authorization_user_agent": "DEFAULT",
              "broker_redirect_uri_registered": false,
              "authorities": [
                {
                  "type": "CIAM",
                  "authority_url": "https://${tenantSubdomain.get()}.ciamlogin.com/${tenantId.get()}",
                  "default": true
                }
              ],
              "logging": { "pii_enabled": false, "log_level": "ERROR", "logcat_enabled": false }
            }
            """.trimIndent() + "\n",
        )
    }
}

abstract class VerifyNoFakeSignInTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val fakeSources: DirectoryProperty

    @get:Classpath
    abstract val jars: ListProperty<RegularFile>

    @get:Classpath
    abstract val directories: ListProperty<Directory>

    @TaskAction
    fun verify() {
        val fakes = fakeClasses()
        check(fakes.isNotEmpty()) { "Found no classes in ${fakeSources.get().asFile}" }
        val classes = compiledClasses()
        check("dk/rohden/denz/auth/data/MsalAuthClient" in classes) { "The classes of the build are incomplete" }
        // Generated classes carry the name of their source class up to a $ or _.
        val found =
            classes.filter { name ->
                val outer = name.substringBefore('$').substringBefore('_')
                outer in fakes ||
                    (name.startsWith("dk/rohden/denz/") && outer.substringAfterLast('/').startsWith("Fake"))
            }
        check(found.isEmpty()) { "Fake sign-in code would ship:\n" + found.sorted().joinToString("\n") { "  $it" } }
    }

    private fun fakeClasses(): Set<String> =
        fakeSources
            .get()
            .asFile
            .walk()
            .filter { it.extension == "kt" }
            .flatMap { file ->
                val source = file.readText()
                val path = checkNotNull(packageName.find(source)) { "$file has no package" }.groupValues[1]
                val declared = declaration.findAll(source).map { it.groupValues[1] } + "${file.nameWithoutExtension}Kt"
                declared.map { "${path.replace('.', '/')}/$it" }
            }.toSet()

    private fun compiledClasses(): List<String> {
        val inDirectories =
            directories.get().flatMap { directory ->
                val root = directory.asFile
                root
                    .walk()
                    .filter { it.isFile }
                    .map { it.relativeTo(root).invariantSeparatorsPath }
                    .toList()
            }
        val inJars =
            jars.get().flatMap { jar ->
                ZipFile(jar.asFile).use { zip ->
                    zip
                        .entries()
                        .asSequence()
                        .map { it.name }
                        .toList()
                }
            }
        return (inDirectories + inJars).filter { it.endsWith(".class") }.map { it.removeSuffix(".class") }
    }

    private companion object {
        val packageName = Regex("""(?m)^package ([\w.]+)""")
        val declaration = Regex("""(?m)^(?:\w+ )*(?:class|object|interface) (\w+)""")
    }
}

/** Hands a generator's sources to the Android build, which needs the directory as a task output. */
abstract class CollectSourcesTask
    @Inject
    constructor(
        private val files: FileSystemOperations,
    ) : DefaultTask() {
        @get:InputDirectory
        @get:PathSensitive(PathSensitivity.RELATIVE)
        abstract val sources: DirectoryProperty

        @get:OutputDirectory
        abstract val output: DirectoryProperty

        @TaskAction
        fun collect() {
            files.sync {
                from(sources)
                into(output)
            }
        }
    }

fun ResolvedComponentResult.moduleCoordinates(): Set<String> {
    val visited = mutableSetOf<ResolvedComponentResult>()
    val pending = ArrayDeque(listOf(this))
    while (pending.isNotEmpty()) {
        val component = pending.removeFirst()
        if (visited.add(component)) {
            component.dependencies
                .filterIsInstance<ResolvedDependencyResult>()
                .forEach { pending.addLast(it.selected) }
        }
    }
    return visited
        .mapNotNull { it.id as? ModuleComponentIdentifier }
        .map { "${it.group}:${it.module}" }
        .toSet()
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
    alias(libs.plugins.roborazzi)
    alias(libs.plugins.baselineprofile)
    alias(libs.plugins.androidx.room)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ksp)
    alias(libs.plugins.openapi.generator)
}

room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    jvmToolchain(21)
}

val authProperties =
    Properties().apply {
        providers
            .fileContents(layout.projectDirectory.file("auth/dev.properties"))
            .asText
            .get()
            .reader()
            .use(::load)
    }

fun authProperty(name: String): String =
    checkNotNull(authProperties.getProperty(name)) { "auth/dev.properties must define $name" }

android {
    namespace = "dk.rohden.denz"
    compileSdk = 37

    defaultConfig {
        applicationId = "dk.rohden.denz"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["clearPackageData"] = "false"
        manifestPlaceholders["msalRedirectPath"] = "/${authProperty("signatureHash")}"
        buildConfigField("String", "TENANT_ID", "\"${authProperty("tenantId")}\"")
        buildConfigField("String", "API_BASE_URL", "\"${authProperty("apiBaseUrl")}\"")
        buildConfigField("String", "API_SCOPE", "\"${authProperty("apiScope")}\"")
        buildConfigField("String", "PRIVACY_POLICY_URL", "\"${authProperty("apiBaseUrl")}privacy\"")
        buildConfigField("String", "ACCOUNT_DELETION_URL", "\"${authProperty("apiBaseUrl")}account-deletion\"")
    }

    signingConfigs {
        // Committed and shared by every machine and CI because the sign-in redirect is bound to the signing
        // certificate. These are the Android SDK's public debug credentials.
        getByName("debug") {
            storeFile = rootProject.file("keystores/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("debug")
        }
        // The debug build with a fake sign-in instead of MSAL, for the Maestro journeys only.
        create("e2e") {
            initWith(getByName("debug"))
        }
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    lint {
        warningsAsErrors = true
        abortOnError = true
        error += "UnspecifiedImmutableFlag"
        // GradleDependency: flags a newer compose-bom than the pinned one; versions are bumped deliberately, not by lint.
        // ObsoleteLintCustomCheck: androidx.lifecycle's lint.jar uses a Kotlin API this AGP's lint lacks, so only its
        // UnsafeLifecycleWhenUsage and RepeatOnLifecycleWrongUsage checks are skipped (no code in the app uses either API).
        disable += setOf("GradleDependency", "ObsoleteLintCustomCheck")
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        unitTests {
            isIncludeAndroidResources = true
            // One test JVM per four cores: 4-core CI runners stay at one.
            // The default 512 MB is too small for a full run: Konsist's parsed sources and the coverage data stay in
            // memory beside the Robolectric sandbox, and the live heap reaches about 1 GB.
            all {
                it.maxParallelForks = (Runtime.getRuntime().availableProcessors() / 4).coerceAtLeast(1)
                it.maxHeapSize = "2g"
            }
        }
    }
}

// The Denz API client is generated from the committed description into the build directory; nothing of it is committed.
val apiClientDirectory = layout.buildDirectory.dir("openapi-client")
val generateApiClient =
    tasks.register<GenerateTask>("generateApiClient") {
        generatorName.set("kotlin")
        library.set("jvm-retrofit2")
        inputSpec.set(rootProject.file("../backend/openapi/denz-api.json").invariantSeparatorsPath)
        outputDir.set(apiClientDirectory.get().asFile.invariantSeparatorsPath)
        cleanupOutput.set(true)
        apiPackage.set("dk.rohden.denz.data.api")
        modelPackage.set("dk.rohden.denz.data.api.model")
        packageName.set("dk.rohden.denz.data.api")
        // The interfaces, the models and the one helper they import; not the generator's own HTTP client or tests.
        globalProperties.set(
            mapOf(
                "apis" to "",
                "models" to "",
                "supportingFiles" to "CollectionFormats.kt",
                "apiDocs" to "false",
                "modelDocs" to "false",
            ),
        )
        // A field value is any JSON scalar or null.
        typeMappings.set(mapOf("AnyType" to "JsonPrimitive"))
        importMappings.set(mapOf("JsonPrimitive" to "kotlinx.serialization.json.JsonPrimitive"))
        configOptions.set(
            mapOf(
                "serializationLibrary" to "kotlinx_serialization",
                "useCoroutines" to "true",
                "useResponseAsReturnType" to "false",
            ),
        )
    }
val collectApiClient =
    tasks.register<CollectSourcesTask>("collectApiClient") {
        dependsOn(generateApiClient)
        sources.set(apiClientDirectory.map { it.dir("src/main/kotlin") })
    }

val composeReportsDirectory = layout.buildDirectory.dir("compose_compiler/debug")

tasks.withType<KotlinCompile>().matching { it.name == "compileDebugKotlin" }.configureEach {
    outputs.dir(composeReportsDirectory)
    compilerOptions.freeCompilerArgs.addAll(
        composeReportsDirectory.map {
            listOf("-P", "plugin:androidx.compose.compiler.plugins.kotlin:reportsDestination=${it.asFile.absolutePath}")
        },
    )
}

roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
}

baselineProfile {
    saveInSrc = true
    mergeIntoMain = true
    automaticGenerationDuringBuild = false
    dexLayoutOptimization = true
}

// Timing bounds and profile coverage run only at the release performance gate, which sets -PperformanceGate.
val performanceGate = providers.gradleProperty("performanceGate").isPresent

tasks.withType<Test>().configureEach {
    inputs.dir("src/main/generated/baselineProfiles").withPathSensitivity(PathSensitivity.RELATIVE)
    filter {
        listOf("*TimingTest", "*.BaselineProfileCoverageTest").forEach {
            if (performanceGate) includeTestsMatching(it) else excludeTestsMatching(it)
        }
    }
}

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    source.setFrom(
        "src/main/kotlin",
        "src/debug/kotlin",
        "src/release/kotlin",
        "src/msal/kotlin",
        "src/e2e/kotlin",
        "src/test/kotlin",
        "src/testDebug/kotlin",
        "src/androidTest/kotlin",
    )
}

kover {
    reports {
        filters {
            excludes {
                classes(
                    "dk.rohden.denz.MainActivity",
                    "*ComposableSingletons*",
                    "*.BuildConfig",
                    // A thin adapter over MSAL that the JVM cannot run; MsalSmokeTest and the owner's check cover it.
                    "dk.rohden.denz.auth.data.MsalAuthClient*",
                    "dk.rohden.denz.data.api.*",
                    "dk.rohden.denz.*.db.*_Impl*",
                    "dk.rohden.denz.*.user.*_Impl*",
                    "dk.rohden.denz.di.*Factory",
                    "dk.rohden.denz.home.ui.HomeViewModel_Factory*",
                    "dk.rohden.denz.home.ui.*HiltModules*",
                    "*GeneratedInjector",
                )
                packages("hilt_aggregated_deps")
                annotatedBy("androidx.compose.ui.tooling.preview.Preview")
            }
        }
        verify {
            rule {
                minBound(80)
            }
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive)
    implementation(libs.androidx.compose.material3.adaptive.layout)
    implementation(libs.androidx.compose.material3.adaptive.navigation)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    implementation(libs.androidx.core)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.process)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.msal)
    implementation(libs.okhttp)
    implementation(libs.retrofit)
    implementation(libs.retrofit.converter.kotlinx.serialization)
    implementation(libs.vico.compose.m3)
    ksp(libs.androidx.room.compiler)
    ksp(libs.hilt.compiler)
    ksp(libs.androidx.hilt.compiler)
    // Hilt 2.61's processor otherwise cannot read Kotlin 2.5 metadata.
    ksp(libs.kotlin.metadata.jvm)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    baselineProfile(project(":benchmark"))

    detektPlugins(libs.compose.rules.detekt)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.assertk)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.konsist)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.accessibility.check)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
    testImplementation(libs.turbine)
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.androidx.room.compiler)
    kspTest(libs.hilt.compiler)
    kspTest(libs.kotlin.metadata.jvm)

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // compose-ui-test brings Espresso 3.5, which calls InputManager.getInstance, removed on API 35+.
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.uiautomator)
    androidTestUtil(libs.androidx.test.orchestrator)
    androidTestImplementation(libs.assertk)
    androidTestImplementation(libs.androidx.room.testing)

    constraints {
        // accessibility-test-framework (via roborazzi-accessibility-check) pulls protobuf-javalite 3.19.1 (GHSA-4gg5-vx3j-xwc7,
        // GHSA-735f-pc8j-v9w8, GHSA-h4h5-3hr4-j3g2) and jsoup 1.15.1 (GHSA-65r4-943x-97jj, GHSA-gp7f-rwcx-9369, GHSA-pmhh-3w7g-xqp8).
        testImplementation(libs.protobuf.javalite)
        testImplementation(libs.jsoup)
    }
}

val releaseMergedManifest: RegularFileProperty = objects.fileProperty()
val releaseBackupRules = objects.fileCollection()

val verifyNoFakeSignIn =
    tasks.register("verifyNoFakeSignIn") {
        group = "verification"
        description = "Fails when the debug or release classes contain the fake sign-in of the e2e build."
    }

// The build types with the fake sign-in: the journeys' e2e build, and the benchmark and profile builds, which need a
// signed-in account without a tenant. None of them is installed by users or the owner.
val fakeSignInBuildTypes = setOf("e2e", "benchmarkRelease", "nonMinifiedRelease")

androidComponents {
    beforeVariants(selector().withBuildType("e2e")) { builder ->
        (builder as HasUnitTestBuilder).enableUnitTest = false
    }
    onVariants { variant ->
        variant.sources.kotlin?.addGeneratedSourceDirectory(collectApiClient, CollectSourcesTask::output)
        // The real sign-in code is in every build type without the fakes.
        if (variant.buildType !in fakeSignInBuildTypes) {
            variant.sources.kotlin?.addStaticSourceDirectory("src/msal/kotlin")
        } else if (variant.buildType != "e2e") {
            variant.sources.kotlin?.addStaticSourceDirectory("src/e2e/kotlin")
        }
        // initWith copies no source sets: e2e reports StrictMode violations as debug does.
        if (variant.buildType == "e2e") variant.sources.kotlin?.addStaticSourceDirectory("src/debug/kotlin")
        if (variant.buildType == "debug" || variant.buildType == "release") {
            val suffix = variant.name.replaceFirstChar(Char::uppercase)
            val check =
                tasks.register<VerifyNoFakeSignInTask>("verify${suffix}HasNoFakeSignIn") {
                    fakeSources.set(layout.projectDirectory.dir("src/e2e/kotlin"))
                }
            variant.artifacts
                .forScope(ScopedArtifacts.Scope.PROJECT)
                .use(check)
                .toGet(ScopedArtifact.CLASSES, VerifyNoFakeSignInTask::jars, VerifyNoFakeSignInTask::directories)
            verifyNoFakeSignIn.configure { dependsOn(check) }
        }
        val taskName = "generate${variant.name.replaceFirstChar(Char::uppercase)}MsalConfig"
        val msalConfig =
            tasks.register<GenerateMsalConfigTask>(taskName) {
                clientId.set(authProperty("clientId"))
                tenantId.set(authProperty("tenantId"))
                tenantSubdomain.set(authProperty("tenantSubdomain"))
                packageName.set(variant.applicationId)
                signatureHash.set(authProperty("signatureHash"))
            }
        variant.sources.res?.addGeneratedSourceDirectory(msalConfig, GenerateMsalConfigTask::output)
    }
    onVariants(selector().withBuildType("release")) { variant ->
        releaseMergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        releaseBackupRules.from(
            variant.sources.res
                ?.all
                ?.map { it.flatten() },
        )
    }
}

// Time limits and the thread dump of a hung run.
apply(from = "test-timeout.gradle.kts")

// On CI the logged `started` events show where a hung run was. Robolectric downloads its Android jar from inside the
// test JVM with no timeout of its own, so a stalled connection would block for ever.
tasks.withType<Test>().configureEach {
    systemProperty("sun.net.client.defaultConnectTimeout", "60000")
    systemProperty("sun.net.client.defaultReadTimeout", "60000")
    if (providers.environmentVariable("CI").isPresent) testLogging.events("started")
    // `UncaughtExceptionsBeforeTest` names its cause only in the full trace.
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}

// The merged release manifest is checked by MergedReleaseManifestTest, which shares its rules with ReleaseManifestPolicyTest.
tasks.withType<Test>().configureEach {
    val manifest = releaseMergedManifest
    val backupRules =
        releaseBackupRules.asFileTree.matching {
            include("xml*/data_extraction_rules.xml", "xml*/backup_rules.xml", "xml*/network_security_config.xml")
        }
    inputs.file(manifest).withPropertyName("releaseMergedManifest")
    inputs.files(backupRules).withPropertyName("releaseBackupRules")
    jvmArgumentProviders +=
        CommandLineArgumentProvider {
            listOf("-Ddenz.releaseManifest=${manifest.get().asFile}", "-Ddenz.releaseBackupRules=${backupRules.asPath}")
        }
}

val writeReleaseRuntimeDependencies =
    tasks.register<WriteRuntimeDependenciesTask>("writeReleaseRuntimeDependencies") {
        description = "Writes the release runtime dependency coordinates that the bundled licences index must cover."
        coordinates.set(
            configurations
                .named("releaseRuntimeClasspath")
                .flatMap { it.incoming.resolutionResult.rootComponent }
                .map { it.moduleCoordinates() },
        )
        output.set(layout.buildDirectory.file("licences/release-runtime-dependencies.txt"))
    }

// LicencesIndexCompletenessTest fails when a release runtime dependency has no entry in the bundled licences index.
tasks.withType<Test>().configureEach {
    val dependencies = writeReleaseRuntimeDependencies.flatMap { it.output }
    inputs.file(dependencies).withPropertyName("releaseRuntimeDependencies")
    jvmArgumentProviders +=
        CommandLineArgumentProvider { listOf("-Ddenz.releaseRuntimeDependencies=${dependencies.get().asFile}") }
}

// SigningTest checks that the debug, release and e2e build types sign with the committed keystore.
tasks.withType<Test>().configureEach {
    val signingStores =
        listOf("debug", "release", "e2e").map { buildType ->
            val store =
                android.buildTypes
                    .getByName(buildType)
                    .signingConfig
                    ?.storeFile
            "-Ddenz.signingStore.$buildType=$store"
        }
    jvmArgumentProviders += CommandLineArgumentProvider { signingStores }
    inputs.file(rootProject.file("keystores/debug.keystore")).withPathSensitivity(PathSensitivity.RELATIVE)
}

// The sync tests read the contracts the backend shares, so a change to them re-runs the tests.
tasks.withType<Test>().configureEach {
    val contracts = rootProject.file("../backend/contracts")
    inputs.dir(contracts).withPropertyName("syncContracts").withPathSensitivity(PathSensitivity.RELATIVE)
    jvmArgumentProviders += CommandLineArgumentProvider { listOf("-Ddenz.contracts=$contracts") }
    // The nightly run sets this to try more histories in the property tests.
    inputs.property("propertyHistories", providers.environmentVariable("DENZ_PROPERTY_HISTORIES").orElse(""))
}

tasks.register("verifyReleaseManifest") {
    group = "verification"
    description =
        "Checks release manifest permissions, exported components, cleartext, and backup policy (including backup rules XML)."
    dependsOn("testDebugUnitTest")
}
tasks.register<CheckComposeStabilityTask>("composeStabilityCheck") {
    group = "verification"
    description =
        "Fails when a *UiState or a designsystem parameter becomes unstable, or when more composables stop being skippable."
    dependsOn("compileDebugKotlin")
    reports.set(composeReportsDirectory)
    baseline.set(layout.projectDirectory.file("config/compose-stability-baseline.properties"))
}
