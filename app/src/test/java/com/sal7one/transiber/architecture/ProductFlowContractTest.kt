package com.sal7one.transiber.architecture

import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.core.workspace.WorkspaceInput
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import com.sal7one.transiber.platform.android.storage.history.WorkspaceDraft
import com.sal7one.transiber.ui.AppNavigation
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Test
import org.junit.Assert.*

class ProductFlowContractTest {
    private fun binding(op:OfflineExtensionProtocol.Operation, name:String, call:suspend (OfflineTaskRequest<String>)->OfflineTaskOutput)=
        OfflineProviderBinding<String>(name,OfflineExtensionProtocol.Descriptor(name,name,listOf(op)),true){_,request->call(request)}

    @Test fun failedTranslationKeepsRecognitionAndRetriesOnlyFailedStage()=runBlocking{
        val recognize=OfflineNativeOperations.recognition("ocr",setOf("en"),"image/png")
        val translate=OfflineNativeOperations.translation(setOf("en"),setOf("zh"))
        var ocrCalls=0;var translationCalls=0
        val session=OfflineTaskSession<String>(this)
        try{
            session.loadNative{listOf(
                binding(recognize,"ocr"){request->assertEquals("image",request.input);ocrCalls++;OfflineTaskArtifact("recognized")},
                binding(translate,"translate"){request->assertEquals("recognized",request.text);translationCalls++;if(translationCalls==1)error("retry me");OfflineTaskArtifact("translated")}
            )}
            withTimeout(3000){session.state.first{!it.busy && it.providers.size==2}}
            session.selectProvider("ocr");session.select(recognize);session.setSource("en");session.setInput("image")
            session.setTranslation(OfflineTaskChoice("translate",translate.id));session.setTranslationTarget("zh")
            assertTrue(session.state.value.canRun)
            session.run()
            val failed=withTimeout(3000){session.state.first{!it.busy && it.execution?.finished==true}}
            assertEquals(OfflineStageStatus.COMPLETE,failed.execution!!.stages[0].status)
            assertEquals("recognized",failed.execution!!.stages[0].text)
            assertEquals(OfflineStageStatus.FAILED,failed.execution!!.stages[1].status)
            session.retryFailed()
            val done=withTimeout(3000){session.state.first{!it.busy && it.execution?.successful==true}}
            assertEquals("translated",done.output!!.text)
            assertEquals(listOf("recognized","translated"),done.output!!.stages.map{it.text})
            assertEquals(1,ocrCalls);assertEquals(2,translationCalls)
        }finally{session.close()}
        Unit
    }

    @Test fun savedOutputCannotAttachToChangedSourceOrDirection(){
        val input=WorkspaceInput(0,"original",3,3000)
        val d=WorkspaceDraft(input,"result","en","zh","original",3)
        assertEquals("result",d.resultFor(input,WorkspaceDirection("en","zh",0)))
        assertEquals("",d.resultFor(input.copy(text="edited"),WorkspaceDirection("en","zh",0)))
        assertEquals("",d.resultFor(input,WorkspaceDirection("zh","en",0)))
        assertEquals("",d.resultFor(input,WorkspaceDirection("en","zh",1)))
    }

    @Test fun settingsChildrenRetainOriginAndRestore(){
        for(page in 18..22){
            val nav=AppNavigation.initial(11).open(page)
            assertEquals(page,nav.page)
            assertEquals(11,nav.back().page)
            assertEquals(page,AppNavigation.restore(nav.save()).page)
        }
    }
}
