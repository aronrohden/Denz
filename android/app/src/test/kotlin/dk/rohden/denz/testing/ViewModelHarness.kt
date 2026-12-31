package dk.rohden.denz.testing

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain

private const val DEBOUNCE_MILLIS = 300L
private const val TIMEOUT_MILLIS = 10_000L

/** View models on a test main dispatcher, over the real storage of [data]. */
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelHarness(
    private val awaitWrites: () -> Unit,
) : AutoCloseable {
    constructor(data: MasterDataFixture) : this({ data.awaitWrites() })

    private val scheduler = TestCoroutineScheduler()
    val store = ViewModelStore()
    private val scopes = mutableListOf<Job>()
    private val cancelled = mutableListOf<Job>()

    init {
        Dispatchers.setMain(StandardTestDispatcher(scheduler))
    }

    // Room answers on its own threads, so the main dispatcher is run until the state is there.
    fun awaitTrue(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + TIMEOUT_MILLIS
        scheduler.runCurrent()
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out" }
            Thread.sleep(5)
            scheduler.runCurrent()
        }
    }

    /** Moves the main dispatcher's clock on. */
    fun advanceBy(millis: Long) {
        scheduler.advanceTimeBy(millis)
        scheduler.runCurrent()
    }

    /** Runs what the main dispatcher has been given. */
    fun runCurrent() = scheduler.runCurrent()

    fun <T : ViewModel> register(
        key: String,
        viewModel: T,
    ): T {
        val factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <V : ViewModel> create(modelClass: Class<V>): V = viewModel as V
            }
        scopes += viewModel.viewModelScope.coroutineContext.job
        return ViewModelProvider(store, factory)[key, viewModel::class.java]
    }

    /** Ends [scope], whose work comes to the main dispatcher from other threads, before that dispatcher is reset. */
    fun endOnClose(scope: CoroutineScope) {
        cancelled += scope.coroutineContext.job
    }

    /** Ends the view models and returns once their work is over, so that what it reads can be closed. */
    fun clear() {
        store.clear()
        awaitTrue { scopes.all { it.isCompleted } }
    }

    /** Lets the debounce pass and waits until the writes are stored. */
    fun settle() {
        scheduler.advanceTimeBy(DEBOUNCE_MILLIS)
        scheduler.runCurrent()
        awaitWrites()
    }

    // A cancelled coroutine that is still on another thread comes back to the main dispatcher to finish, which must
    // not happen while that dispatcher is being reset.
    override fun close() {
        store.clear()
        cancelled.forEach { it.cancel() }
        awaitTrue { (scopes + cancelled).all { it.isCompleted } }
        Dispatchers.resetMain()
    }
}
