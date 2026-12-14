package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.modules.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test

class FileTaskEmptyResultTest {
    private fun binding(op:OfflineExtensionProtocol.Operation,name:String,call:suspend(OfflineTaskRequest<String>)->OfflineTaskOutput)=
        OfflineProviderBinding<String>(name,OfflineExtensionProtocol.Descriptor(name,name,listOf(op)),true){_,req->call(req)}
    @Test fun emptyRecognitionIsNotACompletedFileTaskAndCanRetry()=runBlocking{
        val op=OfflineNativeOperations.recognition("ocr",setOf("en"),"image/png")
        var calls=0
        val session=OfflineTaskSession<String>(this)
        try{
            session.loadNative{listOf(binding(op,"ocr"){assertEquals("fixture.png",it.input);calls++;OfflineTaskArtifact(if(calls==1)"" else "recognized")})}
            withTimeout(3000){session.state.first{!it.busy && it.providers.size==1}}
            session.setInput("fixture.png")
            assertTrue(session.state.value.canRun)
            session.run()
            val failed=withTimeout(3000){session.state.first{!it.busy && it.execution?.finished==true}}
            assertFalse(failed.execution!!.successful)
            assertEquals(OfflineStageStatus.FAILED,failed.execution!!.stages.single().status)
            assertNull(failed.output)
            assertTrue(failed.execution!!.error!!.isNotBlank())
            session.retryFailed()
            val done=withTimeout(3000){session.state.first{!it.busy && it.execution?.successful==true}}
            assertEquals("recognized",done.output!!.text)
            assertEquals(2,calls)
        }finally{session.close()}
        Unit
    }
    @Test fun blankTranslationMarksTheCorrectStageFailedAndRetriesWithoutOcr()=runBlocking{
        val recognition=OfflineNativeOperations.recognition("ocr",setOf("en"),"image/png")
        val translation=OfflineNativeOperations.translation(setOf("en"),setOf("zh"))
        var ocr=0;var mt=0
        val session=OfflineTaskSession<String>(this)
        try{
            session.loadNative{listOf(binding(recognition,"ocr"){ocr++;OfflineTaskArtifact("recognized")},
                binding(translation,"mt"){assertEquals("recognized",it.text);mt++;OfflineTaskArtifact(if(mt==1)"   " else "翻译")})}
            withTimeout(3000){session.state.first{!it.busy && it.providers.size==2}}
            session.setInput("fixture.png")
            session.setTranslation(OfflineTaskChoice("mt",translation.id))
            session.setTranslationTarget("zh")
            session.run()
            val failed=withTimeout(3000){session.state.first{!it.busy && it.execution?.finished==true}}
            assertFalse(failed.execution!!.successful)
            assertEquals(OfflineStageStatus.COMPLETE,failed.execution!!.stages[0].status)
            assertEquals("recognized",failed.execution!!.stages[0].text)
            assertEquals(OfflineStageStatus.FAILED,failed.execution!!.stages[1].status)
            assertTrue(failed.execution!!.error!!.isNotBlank())
            session.retryFailed()
            val done=withTimeout(3000){session.state.first{!it.busy && it.execution?.successful==true}}
            assertEquals("翻译",done.output!!.text)
            assertEquals(1,ocr);assertEquals(2,mt)
        }finally{session.close()}
        Unit
    }
}
