package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A frozen plan is validated before execution. Intermediate results are always released.
 * Only declared text-producing recognition/translation can feed another stage.
 * A batch file operation never claims to implement a streaming audio or camera engine.
 */
class OfflineTaskService<F> {
    /** Resolve an already selected model binding, then execute the ordinary recognition task.
     * No fallback is allowed when the requested model is absent. */
    suspend fun recognizeFile(input:F,kind:String,language:String,providerKey:String?,
                              providers:List<OfflineProviderBinding<F>>):String? {
        require(kind=="ocr" || kind=="asr")
        val binding=providers.firstOrNull{binding->binding.builtIn &&
            (providerKey==null || binding.key==providerKey) &&
            binding.descriptor.operations.any{it.kind==kind && it.taskKind()==OfflineTaskKind.RECOGNITION && binding.supports(it,language,"")}}
            ?:return null
        val operation=binding.descriptor.operations.first{it.kind==kind && it.taskKind()==OfflineTaskKind.RECOGNITION && binding.supports(it,language,"")}
        return run(listOf(OfflineTaskStep(binding,operation,language,"")),input,"",emptySet()).use{
            check(it.text.isNotBlank()){"No text was recognized in the selected file"}
            it.text
        }
    }

    suspend fun run(plan: List<OfflineTaskStep<F>>, input: F?, text: String, trusted: Set<String>,
                    progress:(Int,OfflineStageStatus,String,String?)->Unit={_,_,_,_->}): OfflineTaskResult {
        require(plan.size in 1..3)
        plan.forEachIndexed { index, step ->
            require(step.binding.builtIn || step.binding.key in trusted) { "Trust the selected provider before execution" }
            require(step.binding.supports(step.operation,step.source,step.target)) { "Unsupported operation or language pair" }
            require((index == 0 && input != null) == (step.operation.input == "file"))
            if(index>0) {
                val previous = plan[index-1]
                val language = outputLanguage(previous.operation,previous.source,previous.target)
                require(previous.operation.output == "text" && step.operation.input == "text" && language != null)
                when(step.operation.taskKind()) {
                    OfflineTaskKind.TRANSLATION -> require(previous.operation.taskKind()==OfflineTaskKind.RECOGNITION && step.source==language && step.target!=language)
                    OfflineTaskKind.SPEECH -> require(step.target==language && (step.source.isEmpty() || step.source==language))
                    else -> error("Unsupported workflow connection")
                }
            }
            Protocol.request(step.operation,step.source,step.target,
                if(index==0 && step.operation.input=="text")text else "")
        }
        val results=mutableListOf<OfflineStageText>()
        var owned:OfflineTaskOutput?=null
        suspend fun invoke(index:Int,value:String):OfflineTaskOutput {
            currentCoroutineContext().ensureActive()
            val step=plan[index]
            val request=OfflineTaskRequest(step.operation.id,step.source,step.target,
                if(step.operation.input=="text")value else "",if(index==0)input else null)
            Protocol.request(step.operation,request.source,request.target,request.text)
            progress(index,OfflineStageStatus.RUNNING,"",null)
            try{
                owned?.close();owned=null
                owned=step.binding.invoke(step.operation,request)
                currentCoroutineContext().ensureActive()
                val result=checkNotNull(owned)
                require((result.artifact!=null)==(step.operation.output=="file")){"Provider returned the wrong artifact type"}
                require(result.text.toByteArray(Charsets.UTF_8).size<=Protocol.MAX_TEXT_BYTES){"Provider result exceeds text limit"}
                result.artifact?.let{require(it.isFile && it.length() in 1..Protocol.MAX_FILE_BYTES)}
                // Validate usable language results before publishing COMPLETE.
                // A blank final translation must remain a retryable failed stage;
                // standalone recognition must report that no text was recognized.
                when(step.operation.taskKind()){
                    OfflineTaskKind.RECOGNITION -> require(result.text.isNotBlank()){"No text was recognized in the selected file"}
                    OfflineTaskKind.TRANSLATION -> require(result.text.isNotBlank()){"Translation provider returned empty text"}
                    else -> if(index<plan.lastIndex)require(result.text.isNotBlank()){"No text to pass to the next stage"}
                }
                if(result.text.isNotBlank())results+=OfflineStageText(step.operation.label,result.text)
                progress(index,OfflineStageStatus.COMPLETE,result.text,null)
                return result
            }catch(e:kotlinx.coroutines.CancellationException){
                progress(index,OfflineStageStatus.CANCELLED,"",null);throw e
            }catch(e:Exception){progress(index,OfflineStageStatus.FAILED,"",e.message ?: e.toString());throw e}
            catch(e:LinkageError){progress(index,OfflineStageStatus.FAILED,"",e.message ?: e.toString());throw e}
        }
        try {
            val primary=plan.first()
            val kind=primary.operation.taskKind()
            if(kind==OfflineTaskKind.OTHER){
                // Non-language extension transports retain their explicitly declared operation.
                require(plan.size==1)
                invoke(0,text)
            }else{
                val recognition=kind==OfflineTaskKind.RECOGNITION
                val translationIndex=plan.indexOfFirst{it.operation.taskKind()==OfflineTaskKind.TRANSLATION}
                val speechIndex=plan.indexOfFirst{it.operation.taskKind()==OfflineTaskKind.SPEECH}
                val target=plan.getOrNull(translationIndex)?.target
                val result=TaskService.execute<Unit>(
                    recognition=recognition,
                    acquire={
                        val value=if(recognition)invoke(0,"").text else text
                        val language=if(kind==OfflineTaskKind.SPEECH)primary.target else primary.source
                        LanguageContent("offline-task",value,language.ifBlank{"und"},
                            if(recognition && primary.operation.kind=="ocr")ContentOrigin.IMAGE
                            else if(recognition)ContentOrigin.AUDIO_FILE else ContentOrigin.PROVIDER)
                    },
                    target=target,
                    translation=if(translationIndex<0)null else {content,to->
                        content.translated(invoke(translationIndex,content.text).text,to)
                    },
                    speech=if(speechIndex<0)null else {content->invoke(speechIndex,content.text);Unit}
                )
                // Same-language translation is identity, with no unnecessary adapter invocation.
                if(translationIndex>=0 && speechIndex<0 && result.translation!=null &&
                    (owned==null || recognition && result.original.language==target)){
                    owned?.close();owned=null
                    owned=OfflineTaskArtifact(result.translation.text)
                    results+=OfflineStageText(plan[translationIndex].operation.label,result.translation.text)
                    progress(translationIndex,OfflineStageStatus.COMPLETE,result.translation.text,null)
                }
            }
            return OfflineTaskResult(results.toList(),checkNotNull(owned)).also{owned=null}
        }finally{owned?.close()}
    }
}
