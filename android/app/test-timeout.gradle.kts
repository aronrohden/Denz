import java.time.Duration
import kotlin.concurrent.thread

// A hung test run must fail by itself: a targeted local run (--tests) after 4 minutes, a full or CI run after 15.
// The timeout kills the test JVMs, so their stacks are written to build/reports/hung-tests shortly before it.
val targeted =
    !providers.environmentVariable("CI").isPresent &&
        gradle.startParameter.taskNames.any { it == "--tests" || it.startsWith("--tests=") }

tasks.withType<Test>().configureEach {
    val limit = Duration.ofMinutes(if (targeted) 4 else 15)
    val dump = layout.buildDirectory.file("reports/hung-tests/$name.txt")
    timeout.set(limit)
    doFirst { (this as Test).addTestListener(HungTestDump(limit, dump.get().asFile)) }
}

class HungTestDump(
    private val limit: Duration,
    private val file: File,
) : TestListener {
    private var watchdog: Thread? = null

    override fun beforeSuite(suite: TestDescriptor) {
        if (suite.parent != null) return
        file.delete()
        watchdog =
            thread(isDaemon = true) {
                try {
                    Thread.sleep(limit.minusSeconds(20).toMillis())
                    dump()
                } catch (_: InterruptedException) {
                    // The tests finished in time.
                }
            }
    }

    override fun afterSuite(
        suite: TestDescriptor,
        result: TestResult,
    ) {
        if (suite.parent == null) watchdog?.interrupt()
    }

    override fun beforeTest(testDescriptor: TestDescriptor) = Unit

    override fun afterTest(
        testDescriptor: TestDescriptor,
        result: TestResult,
    ) = Unit

    // Only test JVMs started by this Gradle daemon, not those of builds running beside it.
    private fun dump() {
        val jcmd = "${System.getProperty("java.home")}/bin/jcmd"
        val own =
            ProcessHandle
                .current()
                .descendants()
                .map { it.pid().toString() }
                .toList()
        val testJvms =
            ProcessBuilder(jcmd, "-l")
                .start()
                .inputStream
                .bufferedReader()
                .readLines()
                .filter { "Gradle Test Executor" in it }
                .map { it.substringBefore(' ') }
                .filter { it in own }
        file.parentFile.mkdirs()
        file.writeText("")
        testJvms.forEach { pid ->
            val process =
                ProcessBuilder(jcmd, pid, "Thread.print")
                    .redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.appendTo(file))
                    .start()
            if (!process.waitFor(10, TimeUnit.SECONDS)) process.destroyForcibly()
        }
        Logging.getLogger(HungTestDump::class.java).lifecycle(
            "Tests still running near the $limit limit. Thread dump of ${testJvms.size} test JVM(s): $file",
        )
    }
}
