package dk.rohden.denz.testing

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

private const val TIMEOUT_MILLIS = 10_000L
private const val POLL_MILLIS = 5L
private const val QUIET_MILLIS = 500L

/** Runs its work only when a test asks, one step at a time. */
class GatedDispatcher : CoroutineDispatcher() {
    private val queue = LinkedBlockingQueue<Runnable>()
    private val held = mutableListOf<Runnable>()

    @Volatile
    private var opened = false

    override fun dispatch(
        context: CoroutineContext,
        block: Runnable,
    ) {
        if (opened) Dispatchers.Default.dispatch(context, block) else queue.add(block)
    }

    // A limited view of the default kind would run several steps in one go.
    override fun limitedParallelism(
        parallelism: Int,
        name: String?,
    ): CoroutineDispatcher = this

    /** Runs what has been given to it, including what that gives it in turn. */
    fun runAll() {
        while (true) (queue.poll() ?: return).run()
    }

    /** Stops gating, so that what is left ends by itself. */
    fun open() {
        opened = true
        release()
        while (true) Dispatchers.Default.dispatch(EmptyCoroutineContext, queue.poll() ?: return)
    }

    /** Keeps back the steps that wait now; what is given after this still comes. */
    fun hold() {
        queue.drainTo(held)
    }

    fun release() {
        queue.addAll(held)
        held.clear()
    }

    /** Runs until nothing has come for a while, as after a write whose news has arrived. */
    fun runUntilQuiet() {
        while (true) (queue.poll(QUIET_MILLIS, TimeUnit.MILLISECONDS) ?: return).run()
    }

    /** Runs one step at a time until [condition] holds, waiting for work that other threads hand over. */
    fun runUntil(
        condition: () -> Boolean,
        between: () -> Unit = {},
    ) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out" }
            queue.poll(POLL_MILLIS, TimeUnit.MILLISECONDS)?.run()
            between()
        }
    }
}
