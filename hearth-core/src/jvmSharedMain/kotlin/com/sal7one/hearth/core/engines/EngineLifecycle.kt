package com.sal7one.hearth.core.engines

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * One resident engine per owner, keyed by immutable model/configuration identity.
 * Preparation publishes the handle before crossing a cancellable dispatcher boundary.
 * A cancelled owner is permanently retired; release joins every accepted operation.
 * Native handles and cancellation/destruction implementations remain in adapters.
 */
class EngineLifecycle<K : Any, E : Any>(
    private val open: suspend (K) -> E,
    private val cancelEngine: (E) -> Unit,
    private val closeEngine: suspend (E) -> Unit,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val calls = Mutex()
    private val lock = Any()
    private var resident: Pair<K,E>? = null
    private var retired = false

    val isRetired get() = synchronized(lock) { retired }
    fun <T> inspect(read: (E?) -> T): T = synchronized(lock) { read(resident?.second) }
    fun checkActive() {
        if (synchronized(lock) { retired }) throw CancellationException("Engine owner retired")
    }
    private suspend fun prepareLocked(key: K): E {
        currentCoroutineContext().ensureActive()
        checkActive()
        synchronized(lock) { resident?.takeIf { it.first == key }?.let { return it.second } }
        withContext(io + NonCancellable) {
            val previous = synchronized(lock) { resident.also { resident = null } }
            previous?.second?.let { closeEngine(it) }
            checkActive()
            val next = open(key)
            val accepted = synchronized(lock) {
                if (retired) false else { resident = key to next; true }
            }
            if (!accepted) {
                try { cancelEngine(next) } finally { closeEngine(next) }
                throw CancellationException("Engine owner retired during preparation")
            }
        }
        currentCoroutineContext().ensureActive()
        checkActive()
        return synchronized(lock) { checkNotNull(resident).second }
    }
    suspend fun prepare(key: K) { calls.withLock { prepareLocked(key) } }
    suspend fun <R> use(key: K, dispatcher: CoroutineDispatcher = io, discardOnFailure: Boolean = false,
                        block: suspend (E) -> R): R = calls.withLock {
        try {
            val engine = prepareLocked(key)
            withContext(dispatcher) {
                val result = block(engine)
                checkActive()
                currentCoroutineContext().ensureActive()
                result
            }
        } catch(failure: Throwable) {
            if(discardOnFailure) withContext(io+NonCancellable) {
                try { discardLocked() } catch(cleanup: Throwable) { failure.addSuppressed(cleanup) }
            }
            throw failure
        }
    }
    private suspend fun discardLocked() {
        val previous = synchronized(lock) { resident.also { resident = null } }
        previous?.second?.let { closeEngine(it) }
    }
    /** An idle cache may drop weights without retiring the owning service. */
    suspend fun discard()=withContext(io+NonCancellable){calls.withLock{discardLocked()}}
    suspend fun discardIf(key:K)=withContext(io+NonCancellable){
        calls.withLock{if(synchronized(lock){resident?.first==key})discardLocked()}
    }
    fun cancel() {
        synchronized(lock) {
            if (retired) return
            retired = true
            resident?.second?.let(cancelEngine)
        }
    }
    suspend fun release() = withContext(io + NonCancellable) {
        try { this@EngineLifecycle.cancel() }
        finally {
            calls.withLock { discardLocked() }
        }
    }
}
