package com.sal7one.transiber.downloads

import com.sal7one.transiber.platform.android.resources.downloads.DownloadAttempt
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DownloadAttemptTest {
    @Test fun lateProgressAndFailureCannotConsumeAQueuedRetry(){
        val record=JSONObject().put("phase","Waiting").put("bytes",77L)
        val first=checkNotNull(DownloadAttempt.claim(record))
        record.put("phase","Verifying")
        assertTrue(DownloadAttempt.current(record,first))
        DownloadAttempt.invalidate(record)
        record.put("phase","Paused")
        assertNull(DownloadAttempt.claim(record))
        record.put("phase","Waiting")
        assertFalse(DownloadAttempt.current(record,first))
        DownloadAttempt.interrupt(record,first,IllegalStateException("stale"))
        assertEquals("Waiting",record.getString("phase"))
        val next=checkNotNull(DownloadAttempt.claim(record))
        assertNotEquals(first,next)
        record.put("phase","Installing")
        DownloadAttempt.interrupt(record,first,null)
        assertTrue(DownloadAttempt.current(record,next))
        DownloadAttempt.interrupt(record,next,IllegalStateException("actual failure"))
        assertEquals("actual failure",record.getString("error"))
        assertEquals("Failed",record.getString("phase"))
        assertEquals(77L,record.getLong("bytes"))
    }
    @Test fun completedOrRemovedWorkerCannotRegressToPaused(){
        for(phase in listOf("Installed","Complete")){
            val record=JSONObject().put("phase","Waiting")
            val worker=checkNotNull(DownloadAttempt.claim(record))
            record.put("phase",phase)
            DownloadAttempt.interrupt(record,worker,null)
            assertEquals(phase,record.getString("phase"))
            assertFalse(DownloadAttempt.current(JSONObject(),worker))
        }
    }
}
