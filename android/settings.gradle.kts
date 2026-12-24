pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // MSAL needs com.microsoft.device.display:display-mask, which only Microsoft's feed publishes. The feed
        // serves that group and nothing else.
        exclusiveContent {
            forRepository {
                maven {
                    url =
                        uri(
                            "https://pkgs.dev.azure.com/MicrosoftDeviceSDK/DuoSDK-Public/_packaging/Duo-SDK-Feed/maven/v1",
                        )
                }
            }
            filter { includeGroup("com.microsoft.device.display") }
        }
    }
}

rootProject.name = "denz"

include(":app")
include(":benchmark")
