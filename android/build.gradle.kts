plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.androidx.room) apply false
    alias(libs.plugins.hilt) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.openapi.generator) apply false
    alias(libs.plugins.spotless)
}

// Trivy reads these lockfiles for real dependency versions. Only the compile and runtime classpaths and the
// on-device test utilities (Orchestrator) are locked: locking every configuration would also lock AGP's internal ones,
// which have no lock state.
subprojects {
    dependencyLocking.lockMode.set(LockMode.STRICT)
    configurations
        .matching {
            it.name.matches(Regex("""\w+(Compile|Runtime)Classpath""")) || it.name == "androidTestUtil"
        }.configureEach {
            resolutionStrategy.activateDependencyLocking()
        }
}

spotless {
    kotlin {
        target("**/*.kt")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
    kotlinGradle {
        target("**/*.kts")
        targetExclude("**/build/**")
        ktlint(libs.versions.ktlint.get())
    }
}

tasks.register("quickCheck") {
    group = "verification"
    description = "Runs every JVM-side check that CI requires, without an emulator."
    dependsOn(
        "spotlessCheck",
        ":app:detekt",
        ":app:lintDebug",
        ":app:verifyRoborazziDebug",
        ":app:koverVerifyDebug",
        ":app:composeStabilityCheck",
        ":app:verifyReleaseManifest",
        ":app:verifyNoFakeSignIn",
    )
}
