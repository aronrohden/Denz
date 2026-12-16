package dk.rohden.denz

private const val APP_PACKAGE_PREFIX = "dk.rohden.denz."

enum class MainThreadAccess(
    val description: String,
) {
    DiskRead("main-thread disk read"),
    DiskWrite("main-thread disk write"),
    Network("main-thread network access"),
    Other("resource misuse"),
}

sealed interface ViolationAction {
    val message: String

    data class Crash(
        override val message: String,
    ) : ViolationAction

    data class Log(
        override val message: String,
    ) : ViolationAction
}

fun classifyViolation(
    access: MainThreadAccess,
    stackTrace: List<StackTraceElement>,
): ViolationAction {
    val appFrame = stackTrace.firstOrNull { it.className.startsWith(APP_PACKAGE_PREFIX) }
    val message = "StrictMode: ${access.description} at ${appFrame ?: stackTrace.firstOrNull()}"
    return if (access == MainThreadAccess.Network || appFrame != null) {
        ViolationAction.Crash(message)
    } else {
        ViolationAction.Log(message)
    }
}
