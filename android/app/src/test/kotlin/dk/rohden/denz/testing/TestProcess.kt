package dk.rohden.denz.testing

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry

/** The lifecycle of the app as a whole, in front until a test says otherwise. */
internal class TestProcess : LifecycleOwner {
    private val registry = LifecycleRegistry.createUnsafe(this)
    override val lifecycle: Lifecycle get() = registry

    init {
        registry.currentState = Lifecycle.State.STARTED
    }

    fun leaveFront() {
        registry.currentState = Lifecycle.State.CREATED
    }

    fun comeToFront() {
        registry.currentState = Lifecycle.State.STARTED
    }
}
