package com.sal7one.transiber.architecture

import com.sal7one.transiber.platform.android.tasks.translation.UnderstandingResident
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class UnderstandingResidentTest {
    @Test fun compatibleRequestsShareOneModelAndLeaseThenSwitchAndRelease()=runBlocking{
        val events=mutableListOf<String>()
        val resident=UnderstandingResident<String,String>(
            open={events+="open:$it";it},cancel={events+="cancel:$it"},close={events+="close:$it"},
            acquire={events+="lease";val lease=LocalWorkGate.acquire("understanding fixture")
                AutoCloseable{events+="return";lease.close()}},io=Dispatchers.Unconfined)
        try{
            assertEquals("v1",resident.use("v1"){it})
            assertEquals("v1",resident.use("v1"){it})
            assertEquals(listOf("lease","open:v1"),events)
            assertEquals("understanding fixture",LocalWorkGate.owner.value)
            assertTrue(runCatching{LocalWorkGate.acquire("other workload")}.isFailure)
            assertEquals("v2",resident.use("v2"){it})
            assertEquals(listOf("lease","open:v1","close:v1","open:v2"),events)
        }finally{resident.release()}
        assertEquals(listOf("lease","open:v1","close:v1","open:v2","cancel:v2","close:v2","return"),events)
        assertNull(LocalWorkGate.owner.value)
    }
    @Test fun generationFailureRetiresOwnerAndNextRequestCanReopen()=runBlocking{
        var opened=0;var closed=0
        val resident=UnderstandingResident<String,String>({opened++;it},{},{closed++},
            {LocalWorkGate.acquire("understanding fixture")},Dispatchers.Unconfined)
        try{
            val result=runCatching{resident.use("x"){error("invalid output")}}
            assertEquals("invalid output",result.exceptionOrNull()?.message)
            assertNull(LocalWorkGate.owner.value)
            assertEquals(1,closed)
            assertEquals("x",resident.use("x"){it})
            assertEquals(2,opened)
        }finally{resident.release()}
        assertEquals(2,closed)
        assertNull(LocalWorkGate.owner.value)
    }
    @Test fun cancelledRequestJoinsNativeCleanupBeforeReturningLease()=runBlocking{
        val entered=CompletableDeferred<Unit>()
        val stopped=CompletableDeferred<Unit>()
        val events=mutableListOf<String>()
        val resident=UnderstandingResident<String,String>({it},{events+="cancel";stopped.complete(Unit)},
            {events+="close"}, {val lease=LocalWorkGate.acquire("understanding fixture")
                AutoCloseable{events+="return";lease.close()}},Dispatchers.Unconfined)
        val request=launch{
            resident.use("x"){
                entered.complete(Unit)
                // Simulate native work which only returns after explicit cancel.
                withContext(NonCancellable){stopped.await();events+="joined"}
            }
        }
        try{
            entered.await()
            request.cancelAndJoin()
            assertEquals(listOf("cancel","joined","close","return"),events)
            assertNull(LocalWorkGate.owner.value)
        }finally{resident.release()}
    }
}
