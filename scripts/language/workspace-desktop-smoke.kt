package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.core.workspace.WorkspacePhase
import com.sal7one.hearth.core.workspace.WorkspaceAvailability
import com.sal7one.hearth.core.workspace.WorkspaceResourceStatus
import com.sal7one.hearth.core.workspace.WorkspacePorts
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import java.nio.file.Path

fun main()=runBlocking {
    val session=object:PipelineSession{
        override val id="architecture-fixture"
        override val state=MutableStateFlow(PipelineSnapshot(id,PipelineStatus.RUNNING))
        override val events=MutableSharedFlow<PipelineEvent>()
        override suspend fun cancel(){state.value=state.value.copy(status=PipelineStatus.CANCELLED)}
    }
    val pipeline=object:PipelineService{
        override fun capabilities()=emptyList<EngineDescriptor>()
        override fun start(request:PipelineRequest):PipelineSession{
            session.state.value=PipelineSnapshot(session.id,PipelineStatus.RUNNING)
            return session
        }
    }
    val config=PipelineConfig(translation=EngineSelection("fixture"),sourceLanguage="en",targetLanguage="zh")
    val controller=DesktopWorkspaceController(pipeline,MutableStateFlow(config),Path.of("."),this,
        persist={},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={})
    try{
        val original=LanguageContent("original","horse","en",ContentOrigin.TYPED)
        val direction=WorkspaceDirection("en","zh",0)
        controller.bindContent(original,"zh")
        controller.start(WorkspaceInput.TEXT,original.text,"",null,includeVoice=false,overrideConfig=config,
            task=WorkspaceTask(1,direction,WorkspaceTaskKind.TRANSLATION),content=original)
        withTimeout(3000){controller.state.first{it.snapshot?.status==PipelineStatus.RUNNING}}
        check(controller.languageState.value[WorkspaceTaskKind.TRANSLATION]?.phase==WorkspacePhase.RUNNING)
        session.state.value=PipelineSnapshot(session.id,PipelineStatus.COMPLETED,segments=listOf(CaptionSegment("original","horse","馬")))
        withTimeout(3000){controller.languageState.first{it.translation?.text=="馬"}}
        check(controller.languageState.value.translation==original.translated("馬","zh"))
        withTimeout(3000){controller.state.first{!it.active}}
        val kind=WorkspaceTaskKind.LANGUAGE_UNDERSTANDING
        var explainCalls=0
        val ports=WorkspacePorts(explain={lookup->
            check(lookup.translation?.text=="馬")
            explainCalls++
            LanguageExplanation("A noun",source="fixture")
        })
        val missing=WorkspaceAvailability(WorkspaceResourceStatus.NEEDS_RESOURCES,setOf("explain"))
        check(controller.requestContentOperation(kind,missing,ports)==null)
        check(controller.languageState.value[kind]?.phase==WorkspacePhase.NEEDS_RESOURCES)
        check(explainCalls==0 && controller.languageState.value.translation?.text=="馬")
        val ready=WorkspaceAvailability(WorkspaceResourceStatus.READY,setOf("explain"))
        checkNotNull(controller.requestContentOperation(kind,ready,ports)).join()
        check(controller.languageState.value[kind]?.phase==WorkspacePhase.COMPLETE)
        check(explainCalls==1 && controller.languageState.value.translation?.text=="馬")
        controller.start(WorkspaceInput.TEXT,original.text,"",null,includeVoice=false,overrideConfig=config,
            task=WorkspaceTask(1,direction,WorkspaceTaskKind.TRANSLATION),content=original)
        withTimeout(3000){controller.state.first{it.snapshot?.status==PipelineStatus.RUNNING}}
        controller.invalidateContent()
        val newer=original.copy(id="new",text="new text")
        controller.bindContent(newer,"zh")
        session.state.value=PipelineSnapshot(session.id,PipelineStatus.COMPLETED,segments=listOf(CaptionSegment("original","horse","stale")))
        withTimeout(3000){controller.state.first{!it.active}}
        check(controller.languageState.value.subject?.original==newer)
        check(controller.languageState.value.translation==null)
        check(controller.languageState.value.operations.isEmpty())
        println("Desktop controller publishes to shared workspace and rejects stale pipeline results: PASS")
    }finally{controller.close()}
}
