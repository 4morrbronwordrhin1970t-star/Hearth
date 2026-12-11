package com.sal7one.hearth.core.tasks

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Bounded admission and serialized execution, shared by every session owner. */
class TaskQueue(private val limit:Int=4) {
    private val admitted=MutableStateFlow(0)
    private val work=Mutex()
    init { require(limit in 1..16) }
    fun create(scope:CoroutineScope,complete:()->Unit={},run:suspend ()->Unit):Job =
        checkNotNull(tryCreate(scope,complete,run)) { "Task queue is full ($limit jobs). Finish or cancel a job first." }
    fun tryCreate(scope:CoroutineScope,complete:()->Unit={},run:suspend ()->Unit):Job? {
        while(true) {
            val count=admitted.value
            if(count>=limit)return null
            if(admitted.compareAndSet(count,count+1)) break
        }
        val job=scope.launch(start=CoroutineStart.LAZY) { work.withLock { run() } }
        job.invokeOnCompletion {
            try { complete() } finally {
                while(true) {
                    val count=admitted.value
                    if(admitted.compareAndSet(count,count-1)) break
                }
            }
        }
        return job
    }
}

/** Bounded downstream work. Unlike raw capture queues, these queues contain language tasks.
 * Ordered work rejects overload; replaceable requests retain only the newest pending input.
 * Every feature uses the same admission, drain and retirement operations. */
class TaskInbox<T:Any> private constructor(capacity:Int,latest:Boolean) {
    private val channel=Channel<T>(capacity,if(latest)BufferOverflow.DROP_OLDEST else BufferOverflow.SUSPEND)
    operator fun iterator()=channel.iterator()
    fun offer(value:T):Boolean=channel.trySend(value).isSuccess
    suspend fun submit(value:T)=channel.send(value)
    fun clear(){while(channel.tryReceive().isSuccess)Unit}
    fun finish(){channel.close()}
    fun cancel(){channel.cancel()}
    companion object {
        fun <T:Any> ordered(capacity:Int):TaskInbox<T> {
            require(capacity in 1..64)
            return TaskInbox(capacity,false)
        }
        fun <T:Any> latest():TaskInbox<T> = TaskInbox(1,true)
    }
}
