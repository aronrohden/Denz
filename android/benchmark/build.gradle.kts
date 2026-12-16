plugins {
    alias(libs.plugins.android.test)
    alias(libs.plugins.baselineprofile)
}

kotlin {
    jvmToolchain(21)
}

android {
    namespace = "dk.rohden.denz.benchmark"
    compileSdk = 37
    targetProjectPath = ":app"

    defaultConfig {
        minSdk = 31
        targetSdk = 37
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

baselineProfile {
    useConnectedDevices = true
}

dependencies {
    implementation(libs.androidx.benchmark.macro.junit4)
    implementation(libs.androidx.test.ext.junit)
    implementation(libs.androidx.test.uiautomator)

    constraints {
        // androidx.benchmark pulls wire-runtime 6.4.0 (GHSA-9rm7-3qhh-h2mc, fixed in 6.4.5).
        implementation(libs.wire.runtime)
        implementation(libs.wire.runtime.jvm)
    }
}

// Benchmarks and the profile generator need a prepared device and minutes of runtime, so they run only through
// their own commands, never through the aggregate connectedCheck.
afterEvaluate {
    tasks.named("connectedCheck") { setDependsOn(emptyList<Any>()) }
}
