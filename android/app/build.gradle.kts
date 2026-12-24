import com.android.build.api.artifact.SingleArtifact
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.Properties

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
}

room {
    schemaDirectory("$projectDir/schemas")
}

kotlin {
    jvmToolchain(21)
}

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
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("debug")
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
        // GradleDependency: flags a newer compose-bom than the pinned one; versions are bumped deliberately, not by lint.
        // ObsoleteLintCustomCheck: androidx.lifecycle's lint.jar uses a Kotlin API this AGP's lint lacks, so only its
        // UnsafeLifecycleWhenUsage and RepeatOnLifecycleWrongUsage checks are skipped (no code in the app uses either API).
        disable += setOf("GradleDependency", "ObsoleteLintCustomCheck")
    }

    testOptions {
        execution = "ANDROIDX_TEST_ORCHESTRATOR"
        unitTests {
            isIncludeAndroidResources = true
        }
    }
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

tasks.withType<Test>().configureEach {
    inputs.dir("src/main/generated/baselineProfiles").withPathSensitivity(PathSensitivity.RELATIVE)
}

detekt {
    config.setFrom(rootProject.file("config/detekt/detekt.yml"))
    buildUponDefaultConfig = true
    source.setFrom(
        "src/main/kotlin",
        "src/debug/kotlin",
        "src/release/kotlin",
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
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.text.google.fonts)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.hilt.android)
    implementation(libs.kotlinx.serialization.core)
    implementation(libs.kotlinx.serialization.json)
    ksp(libs.androidx.room.compiler)
    ksp(libs.hilt.compiler)
    // Hilt 2.61's processor otherwise cannot read Kotlin 2.5 metadata.
    ksp(libs.kotlin.metadata.jvm)

    debugImplementation(libs.androidx.compose.ui.test.manifest)

    baselineProfile(project(":benchmark"))

    detektPlugins(libs.compose.rules.detekt)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.assertk)
    testImplementation(libs.junit)
    testImplementation(libs.kotlinx.coroutines.test)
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

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        releaseMergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        releaseBackupRules.from(
            variant.sources.res
                ?.all
                ?.map { it.flatten() },
        )
    }
}

// The merged release manifest is checked by MergedReleaseManifestTest, which shares its rules with ReleaseManifestPolicyTest.
tasks.withType<Test>().configureEach {
    val manifest = releaseMergedManifest
    val backupRules =
        releaseBackupRules.asFileTree.matching {
            include("xml*/data_extraction_rules.xml", "xml*/backup_rules.xml")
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

// SigningTest checks that the debug and release build types sign with the committed keystore.
tasks.withType<Test>().configureEach {
    val signingStores =
        listOf("debug", "release").map { buildType ->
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
