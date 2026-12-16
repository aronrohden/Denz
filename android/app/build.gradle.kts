import com.android.build.api.artifact.SingleArtifact
import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory

abstract class CheckReleaseManifestTask : DefaultTask() {
    @get:InputFile
    abstract val mergedManifest: RegularFileProperty

    @TaskAction
    fun check() {
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(mergedManifest.get().asFile)
        val manifest = document.documentElement
        val violations = mutableListOf<String>()

        if (manifest.children("uses-permission").any { it.androidName() == "android.permission.INTERNET" }) {
            violations += "declares the INTERNET permission"
        }

        val application = manifest.children("application").single()
        if (application.getAttribute("android:allowBackup") == "true") violations += "enables allowBackup"

        val allowedExported = setOf("dk.rohden.denz.MainActivity", "androidx.profileinstaller.ProfileInstallReceiver")
        listOf("activity", "service", "receiver", "provider")
            .flatMap { application.children(it) }
            .filter { it.getAttribute("android:exported") == "true" && it.androidName() !in allowedExported }
            .forEach { violations += "exports ${it.androidName()}" }

        check(violations.isEmpty()) { "Merged release manifest ${violations.joinToString("; ")}" }
    }

    private fun Element.children(tag: String): List<Element> =
        getElementsByTagName(tag).let { nodes -> (0 until nodes.length).map { nodes.item(it) as Element } }

    private fun Element.androidName(): String = getAttribute("android:name")
}

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.detekt)
    alias(libs.plugins.kover)
    alias(libs.plugins.roborazzi)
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
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

roborazzi {
    outputDir.set(layout.projectDirectory.dir("src/test/screenshots"))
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
                classes("dk.rohden.denz.MainActivity", "*ComposableSingletons*", "*.BuildConfig")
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

    debugImplementation(libs.androidx.compose.ui.test.manifest)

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

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    // compose-ui-test brings Espresso 3.5, which calls InputManager.getInstance, removed on API 35+.
    androidTestImplementation(libs.androidx.test.espresso.core)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.assertk)
}

androidComponents {
    onVariants(selector().withBuildType("release")) { variant ->
        tasks.register<CheckReleaseManifestTask>("verifyReleaseManifest") {
            group = "verification"
            description =
                "Fails when the merged release manifest declares INTERNET, enables backup or exports extra components."
            mergedManifest.set(variant.artifacts.get(SingleArtifact.MERGED_MANIFEST))
        }
    }
}
