package io.github.engmohamedhosny.routerpage.signin

import java.util.PriorityQueue
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Delay
import kotlinx.coroutines.DisposableHandle
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.InternalCoroutinesApi

/**
 * A single-threaded dispatcher on a virtual clock: `delay` and `withTimeout` take no real time.
 * (kotlinx-coroutines-test is not a dependency of this project.)
 */
@OptIn(InternalCoroutinesApi::class, ExperimentalCoroutinesApi::class)
class VirtualDispatcher : CoroutineDispatcher(), Delay {

    private class Task(val at: Long, val order: Long, val run: Runnable) : DisposableHandle {
        var disposed = false
        override fun dispose() {
            disposed = true
        }
    }

    private val tasks = PriorityQueue(compareBy<Task>({ it.at }, { it.order }))
    private var order = 0L

    var now = 0L
        private set

    private fun schedule(inMs: Long, run: Runnable): Task =
        Task(now + inMs.coerceAtLeast(0), order++, run).also(tasks::add)

    override fun dispatch(context: CoroutineContext, block: Runnable) {
        schedule(0, block)
    }

    override fun scheduleResumeAfterDelay(timeMillis: Long, continuation: CancellableContinuation<Unit>) {
        val task = schedule(timeMillis) { with(continuation) { resumeUndispatched(Unit) } }
        continuation.invokeOnCancellation { task.dispose() }
    }

    override fun invokeOnTimeout(timeMillis: Long, block: Runnable, context: CoroutineContext): DisposableHandle =
        schedule(timeMillis, block)

    /** Runs [action] when the clock reaches now + [ms]. */
    fun after(ms: Long, action: () -> Unit) {
        schedule(ms) { action() }
    }

    /** Runs everything due up to [untilMs] on the virtual clock. */
    fun run(untilMs: Long = 600_000) {
        var steps = 0
        while (true) {
            val task = tasks.peek() ?: return
            if (task.at > untilMs) {
                now = untilMs
                return
            }
            tasks.poll()
            if (task.disposed) continue
            now = maxOf(now, task.at)
            task.run.run()
            check(++steps < 200_000) { "the tasks never end" }
        }
    }
}
