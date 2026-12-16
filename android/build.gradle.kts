plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.test) apply false
    alias(libs.plugins.baselineprofile) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.detekt) apply false
    alias(libs.plugins.kover) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.spotless)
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
    )
}
