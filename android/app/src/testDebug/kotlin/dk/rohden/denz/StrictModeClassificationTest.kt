package dk.rohden.denz

import assertk.all
import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.doesNotContain
import assertk.assertions.isInstanceOf
import org.junit.Test

class StrictModeClassificationTest {
    private fun frame(className: String) = StackTraceElement(className, "run", "Source.kt", 1)

    @Test
    fun diskReadFromAppCodeCrashes() {
        val action =
            classifyViolation(
                MainThreadAccess.DiskRead,
                listOf(frame("java.io.File"), frame("dk.rohden.denz.home.ui.HomeViewModel")),
            )

        assertThat(action).isInstanceOf<ViolationAction.Crash>()
    }

    @Test
    fun diskReadFromFrameworkAndLibraryCodeOnlyIsLogged() {
        val action =
            classifyViolation(
                MainThreadAccess.DiskRead,
                listOf(
                    frame("java.io.File"),
                    frame("android.app.SharedPreferencesImpl"),
                    frame("androidx.compose.ui.Foo"),
                ),
            )

        assertThat(action).isInstanceOf<ViolationAction.Log>()
    }

    @Test
    fun crashMessageNamesTheAccessAndTheAppFrame() {
        val action =
            classifyViolation(
                MainThreadAccess.DiskWrite,
                listOf(frame("java.io.File"), frame("dk.rohden.denz.home.ui.HomeViewModel")),
            )

        assertThat((action as ViolationAction.Crash).message).all {
            contains("disk write")
            contains("dk.rohden.denz.home.ui.HomeViewModel.run(Source.kt:1)")
        }
    }

    @Test
    fun loggedMessageNamesTheAccessAndTheTopFrame() {
        val action =
            classifyViolation(
                MainThreadAccess.DiskRead,
                listOf(frame("android.app.SharedPreferencesImpl"), frame("androidx.compose.ui.Foo")),
            )

        assertThat(action.message).all {
            contains("disk read")
            contains("android.app.SharedPreferencesImpl.run(Source.kt:1)")
        }
    }

    @Test
    fun resourceMisuseMessageDoesNotClaimItHappenedOnTheMainThread() {
        val action = classifyViolation(MainThreadAccess.Other, listOf(frame("dk.rohden.denz.home.ui.HomeViewModel")))

        assertThat(action.message).doesNotContain("main thread")
    }

    @Test
    fun networkOnTheMainThreadCrashesEvenFromFrameworkCodeOnly() {
        val action =
            classifyViolation(
                MainThreadAccess.Network,
                listOf(frame("java.net.Socket"), frame("com.example.library.HttpClient")),
            )

        assertThat(action).isInstanceOf<ViolationAction.Crash>()
    }
}
