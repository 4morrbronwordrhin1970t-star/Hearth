package com.sal7one.hearth.desktop.features.workspace

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.tasks.LanguageContent
import com.sal7one.hearth.core.tasks.DocumentTranslationOptions
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.hearth.core.workspace.WorkspaceTaskKind
import com.sal7one.hearth.core.workspace.WorkspaceSubject
import com.sal7one.hearth.core.workspace.WorkspaceResourcePlan
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.desktop.WorkspaceInput
import com.sal7one.hearth.desktop.resources.DesktopModelController

/** Admission and execution of the language-panel tasks, independent of Compose.
 * The presentation can preview readiness but never constructs an executable engine route.
 */
internal class DesktopWorkspaceTasks(
    private val controller:DesktopWorkspaceController,
    private val models:DesktopModelController,
){
    fun updateLanguageResources(content:LanguageContent,target:String,inventory:ResourceInventory){
        val subject=WorkspaceSubject(content,target)
        if(controller.languageState.value.subject!=subject)return
        val ports=models.languagePorts(WorkspaceResourcePlan(inventory,subject))
        controller.refreshContentResources(ports)
    }
    fun requestLanguageOperation(content:LanguageContent,target:String,kind:WorkspaceTaskKind,inventory:ResourceInventory){
        val subject=WorkspaceSubject(content,target)
        if(controller.languageState.value.subject!=subject)return
        val plan=WorkspaceResourcePlan(inventory,subject)
        controller.requestContentOperation(kind,plan.availability(kind,controller.languageState.value.key(kind).range),models.languagePorts(plan))
    }

    fun requestParadigm(content:LanguageContent,target:String,lemma:String,inventory:ResourceInventory,page:Int=0){
        val subject=WorkspaceSubject(content,target)
        if(controller.languageState.value.subject!=subject)return
        val plan=WorkspaceResourcePlan(inventory,subject)
        controller.requestParadigm(lemma,plan.availability(WorkspaceTaskKind.MORPHOLOGY,controller.languageState.value.passage),models.languagePorts(plan),page)
    }

    fun translationRequest(config:PipelineConfig,source:String,target:String,explicit:String?):PipelineConfig? {
        val preferred=if(explicit!=null)config.copy(translation=models.verifiedSelection(explicit)) else config
        val request=preferred.copy(sourceLanguage=source,targetLanguage=target,speech=null,voice=null,
            translationCandidates=emptyList())
        if(source==target)return request.copy(translation=null)
        if(explicit==null && controller.capabilities.any{
                it.id==request.translation?.engineId && it.stage==PipelineStage.TRANSLATION && it.kind==EngineKind.CLOUD
            })return request
        return models.languageResources(preferred,controller.capabilities).translation(request,explicit)
    }

    fun translate(content:LanguageContent,task:WorkspaceTask,explicit:String?,document:DocumentTranslationOptions=DocumentTranslationOptions()):Boolean {
        require(task.kind==WorkspaceTaskKind.TRANSLATION && task.direction.source==content.language)
        val request=translationRequest(controller.config.value,content.language,task.direction.target,explicit) ?: return false
        controller.bindContent(content,task.direction.target)
        controller.start(WorkspaceInput.TEXT,content.text,"",null,includeVoice=false,overrideConfig=request,task=task,content=content,documentOptions=document)
        return true
    }

    private fun selection(config:PipelineConfig,stage:PipelineStage,language:String,explicit:String?):EngineSelection? {
        val preferred=if(explicit==null)if(stage==PipelineStage.STT)config.speech else config.voice
            else if(explicit=="espeak-ng")EngineSelection("espeak-bundled")else models.verifiedSelection(explicit) ?: return null
        return models.selectionForLanguage(stage,language,preferred,controller.capabilities)?.takeIf{
            explicit==null || it.modelId==explicit || explicit=="espeak-ng"&&it.engineId=="espeak-bundled"
        }
    }

    fun microphone(task:WorkspaceTask,explicit:String?,deviceId:String?):Boolean {
        require(task.kind==WorkspaceTaskKind.RECOGNITION)
        val config=controller.config.value
        val language=task.direction.source
        val engine=selection(config,PipelineStage.STT,language,explicit) ?: return false
        controller.start(WorkspaceInput.MICROPHONE,"","",deviceId,
            overrideConfig=config.copy(speech=engine,translation=null,translationCandidates=emptyList(),voice=null,
                sourceLanguage=language,targetLanguage=language),task=task)
        return true
    }

    fun read(content:LanguageContent,task:WorkspaceTask,explicit:String?):Boolean {
        require(task.kind==WorkspaceTaskKind.VOICE && task.direction.source==content.language)
        val config=controller.config.value
        val engine=selection(config,PipelineStage.TTS,content.language,explicit) ?: return false
        controller.start(WorkspaceInput.TEXT,content.text,"",null,
            overrideConfig=config.copy(speech=null,translation=null,translationCandidates=emptyList(),voice=engine,
                voiceId=if(engine==config.voice)config.voiceId else "",sourceLanguage=content.language,targetLanguage=content.language),
            task=task,content=content)
        return true
    }
}
