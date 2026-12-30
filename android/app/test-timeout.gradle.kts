import java.time.Duration
import kotlin.concurrent.thread

// A hung test run must fail by itself: a targeted local run (--tests) after 4 minutes, a full or CI run after 15.
// The timeout kills the test JVMs, so their stacks are written to build/reports/hung-tests shortly before it.
val targeted =
    !providers.environmentVariable("CI").isPresent &&
        gradle.startParameter.taskNames.any { it == "--tests" || it.startsWith("--tests=") }

tasks.withType<Test>().configureEach {
    val limit = Duration.ofMinutes(if (targeted) 4 else 15)
    val dumps = layout.buildDirectory.dir("reports/hung-tests/$name")
    timeout.set(limit)
    doFirst { (this as Test).addTestListener(HungTestDump(limit, dumps.get().asFile)) }
}

class HungTestDump(
    private val limit: Duration,
    private val directory: File,
) : TestListener {
    private var watchdog: Thread? = null

    override fun beforeSuite(suite: TestDescriptor) {
        if (suite.parent != null) return
        directory.deleteRecursively()
        watchdog =
            thread(isDaemon = true) {
                try {
                    Thread.sleep(limit.minusSeconds(30).toMillis())
                    dump()
                } catch (_: InterruptedException) {
                    // The tests finished in time.
                } catch (e: Exception) {
                    logger.warn("Could not write the thread dump of the hung tests: $e")
                }
            }
    }

    override fun afterSuite(
        suite: TestDescriptor,
        result: TestResult,
    ) {
        if (suite.parent != null) return
        watchdog?.interrupt()
        watchdog?.join(5_000)
        if (result.resultType == TestResult.ResultType.SUCCESS) directory.deleteRecursively()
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
        directory.mkdirs()
        val list = File(directory, "jvms.txt")
        val listing =
            ProcessBuilder(jcmd, "-l")
                .redirectOutput(list)
                .start()
        if (!listing.waitFor(10, TimeUnit.SECONDS)) {
            listing.destroyForcibly()
            error("jcmd -l did not answer within 10 seconds")
        }
        val testJvms =
            list
                .readLines()
                .filter { "Gradle Test Executor" in it }
                .map { it.substringBefore(' ') }
                .filter { it in own }
        list.delete()
        if (testJvms.isEmpty()) {
            logger.warn("Tests still running near the $limit limit, but found no test JVM to dump.")
            return
        }
        logger.lifecycle(
            "Tests still running near the $limit limit. Thread dump of ${testJvms.size} test JVM(s): $directory",
        )
        // All dumps start before the first wait, so a slow one does not hold back the others.
        testJvms
            .map { pid ->
                ProcessBuilder(jcmd, pid, "Thread.print")
                    .redirectErrorStream(true)
                    .redirectOutput(File(directory, "$pid.txt"))
                    .start()
            }.forEach { if (!it.waitFor(10, TimeUnit.SECONDS)) it.destroyForcibly() }
    }

    private val logger get() = Logging.getLogger(HungTestDump::class.java)
}
