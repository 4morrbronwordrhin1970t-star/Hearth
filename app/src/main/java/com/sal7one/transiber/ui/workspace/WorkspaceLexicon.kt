package com.sal7one.transiber.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.glassPanel
import com.sal7one.hearth.core.tasks.*
import com.sal7one.transiber.ui.resources.LexiconResources
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.tasks.spelling.SpellingStatus

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceLexicon(input:LanguageContent,target:String,workspace:LanguageWorkspaceState,enabled:Boolean,nativeEnabled:Boolean,
    selectionOptions:WorkspaceOperationOptions,onTranslateSelection:()->Unit,onCancelSelection:()->Unit,
    onOperation:(WorkspaceTaskKind)->Unit,onCancel:(WorkspaceTaskKind)->Unit,onCorrection:(String)->Unit,onPassage:(WorkspacePassage)->Unit,
    onClearPassage:()->Unit,onParadigm:(String,Int)->Unit,onCancelParadigm:(String,Int)->Unit,onRead:(String)->Unit,onPrepare:(Set<ModelCapability>)->Unit){
    val kind=LanguageInputPolicy.classify(input.text)
    if(input.text.isBlank())return
    val context=LocalContext.current
    val current=workspace.takeIf{it.subject==WorkspaceSubject(input,target)}
    val passages=remember(input){if(kind==LanguageInputKind.LONG_TEXT)WorkspacePassages.split(input.text)else emptyList()}
    val selected=current?.passage
    val parent=remember(current,selected){current?.let{WorkspaceSelection.evidence(it,selected)}}
    fun openWord(range:WorkspacePassage){
        onPassage(range)
        val previous=current?.let{it.operation(it.key(WorkspaceTaskKind.DICTIONARY,range))}
        if(previous?.phase !in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.RUNNING,WorkspacePhase.NEEDS_RESOURCES))
            onOperation(WorkspaceTaskKind.DICTIONARY)
    }
    val scopedText=selected?.text(input.text)?:input.text
    val subject=WorkspaceSubject(input.copy(text=scopedText),target)
    val lexical=WorkspaceOperationPolicy.withinCurrentLimits(subject,WorkspaceTaskKind.LEXICAL_LOOKUP)
    val canAnalyzeText=WorkspaceOperationPolicy.withinCurrentLimits(subject,WorkspaceTaskKind.TEXT_ANALYSIS)
    val plan=current?.resources
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val lookupStage=current?.get(WorkspaceTaskKind.LEXICAL_LOOKUP)
    val analysisStage=current?.get(WorkspaceTaskKind.TEXT_ANALYSIS)
    val explanationStage=current?.get(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
    val dictionaryStage=current?.get(WorkspaceTaskKind.DICTIONARY)
    val spellingStage=current?.get(WorkspaceTaskKind.SPELLING)
    val morphologyStage=current?.get(WorkspaceTaskKind.MORPHOLOGY)
    val syntaxStage=current?.get(WorkspaceTaskKind.SYNTAX)
    val result=current?.lexicalResult(WorkspaceTaskKind.DICTIONARY)
    val forms=current?.lexicalResult(WorkspaceTaskKind.MORPHOLOGY)?.morphology?:parent?.token?.morphology.orEmpty()
    val spellingResult=current?.lexicalResult(WorkspaceTaskKind.SPELLING)
    val spelling=spellingResult?.spelling
    val suggestions=spellingResult?.suggestions.orEmpty()
    val error=lookupStage?.error
    val analysis=analysisStage?.result
    val analysisBusy=analysisStage?.phase==WorkspacePhase.RUNNING
    val analysisError=analysisStage?.error
    val explanation=explanationStage?.result?.structuredExplanation
    val explainError=explanationStage?.error
    val explaining=explanationStage?.phase==WorkspacePhase.RUNNING
    var showForms by remember(input,target,selected){mutableStateOf(false)}
    var entryDetails by remember(input,target,selected){mutableStateOf(false)}
    var showSources by remember(input,target,selected){mutableStateOf(false)}
    var showSegments by remember(input,target,selected){mutableStateOf(false)}
    var allEntries by remember(input,target,selected){mutableStateOf(false)}
    var resources by remember(input.language){mutableStateOf(false)}
    var showAnalysis by remember(input,target,selected){mutableStateOf(analysisStage!=null)}
    LaunchedEffect(analysisStage?.attempt){if(analysisStage!=null)showAnalysis=true}
    var formPage by remember(input,target,selected){mutableIntStateOf(0)}
    var paradigmLemma by remember(input,target,selected){mutableStateOf<String?>(null)}
    var recentExpanded by remember(input,target){mutableStateOf(false)}
    val recent=current?.let{WorkspaceSelection.recent(it)}.orEmpty()
    val subPassages=remember(input,selected){
        if(scopedText.length<=UnderstandingPrompt.MAX_INPUT)emptyList()
        else if(selected!=null)WorkspaceSelection.subPassages(input.text,selected)
        else WorkspacePassages.split(input.text)
    }
    Column(Modifier.fillMaxWidth().glassPanel().padding(AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
            if(selected!=null)TextButton(onClick=onClearPassage){Text(t("清除選取","Clear selection"))}
            TextButton(onClick={onPrepare(emptySet())}){Text(t("語言資源","Language resources"))}
        }
        if(recent.isNotEmpty()){
            TextButton(onClick={recentExpanded=!recentExpanded}){Text(t("已查詢片段","Recent selections")+" ("+recent.size+")")}
            if(recentExpanded)for(range in recent){
                TextButton(enabled=enabled && range!=selected,onClick={onPassage(range)}){
                    Text(range.text(input.text).replace('\n',' ').take(70)+" · "+(range.start+1)+"–"+range.end)
                }
            }
        }
        if(passages.isNotEmpty()){
            val index=passages.indexOf(selected)
            Text(t("文章語言分析","Document language analysis"),style=MaterialTheme.typography.titleMedium)
            
            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                TextButton(enabled=enabled && index>0,onClick={onPassage(passages[index-1])}){Text(t("上一段","Previous"))}
                Text(if(index<0)t("尚未選擇","Not selected")else "${index+1} / ${passages.size}",modifier=Modifier.weight(1f))
                TextButton(enabled=enabled && index<passages.lastIndex,onClick={onPassage(passages[index+1])}){Text(if(index<0)t("選擇第一段","First passage")else t("下一段","Next"))}
            }
            if(selected==null)return@Column
        }
        if(selected!=null){
            Text(t("選取範圍","Selection")+" · "+(selected.start+1)+"–"+selected.end,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
            SelectionContainer{Text(scopedText,style=MaterialTheme.typography.bodyMedium)}
            parent?.syntax?.let{ctx->
                Text(listOf(ctx.word.lemma,ctx.word.upos,ctx.word.relation+" → "+(ctx.headForm?:t("根節點","ROOT")))
                    .filter{it.isNotBlank()}.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
            }
            val key=current.key(WorkspaceTaskKind.TRANSLATION,selected).copy(options=selectionOptions)
            val stage=current.operation(key)
            FlowRow(Modifier.fillMaxWidth()){
                TextButton(enabled=nativeEnabled,onClick={onRead(scopedText)}){Text(t("朗讀選取文字","Read selection"))}
                if(stage?.phase==WorkspacePhase.RUNNING || stage?.phase==WorkspacePhase.NEEDS_RESOURCES){
                    TextButton(onClick=onCancelSelection){Text(t("取消片段翻譯","Cancel selection translation"))}
                    if(stage.phase==WorkspacePhase.NEEDS_RESOURCES)
                        TextButton(onClick={onPrepare(setOf(ModelCapability.TRANSLATION))}){Text(t("準備翻譯資源","Prepare translation"))}
                }else OutlinedButton(enabled=nativeEnabled,onClick=onTranslateSelection){Text(t("翻譯選取文字","Translate selection"))}
            }
            if(stage?.phase==WorkspacePhase.RUNNING)LinearProgressIndicator(Modifier.fillMaxWidth())
            stage?.error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            stage?.result?.translation?.let{translation->
                Text(t("片段譯文","Selection translation"),style=MaterialTheme.typography.labelLarge)
                SelectionContainer{Text(translation.text,style=MaterialTheme.typography.bodyLarge)}
            }
        }
        if(scopedText.length>UnderstandingPrompt.MAX_INPUT){
            if(subPassages.isNotEmpty()){
                TextButton(onClick={showSegments=!showSegments}){Text(if(showSegments)t("收合段落","Hide passages") else
                    t("分段分析","Analyze by passage")+" · "+subPassages.size)}
                if(showSegments)for((index,range) in subPassages.withIndex()){
                    TextButton(enabled=enabled,onClick={onPassage(range)}){Text((index+1).toString()+" · "+range.text(input.text).take(60))}
                }
            }
            return@Column
        }
        val operations=listOf(
            Triple(WorkspaceTaskKind.DICTIONARY,ModelCapability.DICTIONARY,t("查詞／音標","Dictionary / IPA")),
            Triple(WorkspaceTaskKind.SPELLING,ModelCapability.SPELLING,t("拼寫","Spelling")),
            Triple(WorkspaceTaskKind.MORPHOLOGY,ModelCapability.MORPHOLOGY,t("詞形","Word forms")),
            Triple(WorkspaceTaskKind.SYNTAX,ModelCapability.SYNTAX,t("句法","Syntax")))
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(4.dp)){
            for((operation,capability,title) in operations){
                val stage=current?.get(operation)
                if(WorkspaceOperationPolicy.withinCurrentLimits(subject,operation)){
                    FilterChip(selected=stage?.phase==WorkspacePhase.COMPLETE,enabled=(if(operation==WorkspaceTaskKind.SYNTAX)nativeEnabled else enabled) && stage?.phase!=WorkspacePhase.RUNNING,
                        onClick={if(stage?.phase==WorkspacePhase.NEEDS_RESOURCES)onPrepare(setOf(capability)) else onOperation(operation)},label={Text(title)})
                }
            }
        }
        for((operation,capability,title) in operations){
            val stage=current?.get(operation)?:continue
            when(stage.phase){
                WorkspacePhase.RUNNING->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                    Text(title,Modifier.weight(1f))
                    TextButton(onClick={onCancel(operation)}){Text(t("取消","Cancel"))}
                }
                WorkspacePhase.NEEDS_RESOURCES->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                    Text(title,Modifier.weight(1f))
                    TextButton(onClick={onPrepare(setOf(capability))}){Text(t("準備資源","Prepare"))}
                    TextButton(onClick={onCancel(operation)}){Text(t("取消","Cancel"))}
                }
                WorkspacePhase.UNAVAILABLE->Text(title+" · "+t("無相容資源","Unavailable"),style=MaterialTheme.typography.bodySmall)
                WorkspacePhase.FAILED->Text(title+" · "+stage.error.orEmpty(),color=MaterialTheme.colorScheme.error)
                else->Unit
            }
        }
        if(lexical){
            if(plan?.installedFor(WorkspaceTaskKind.DICTIONARY).isNullOrEmpty() && dictionaryStage?.phase!=WorkspacePhase.NEEDS_RESOURCES)TextButton(onClick={onPrepare(setOf(ModelCapability.DICTIONARY))}){Text(t("準備詞典／音標","Prepare dictionary / IPA"))}
            TextButton(onClick={resources=!resources}){Text(t("個別資源與匯入","Individual resources and import"))}
            if(resources){LexiconResources(input.language);LexiconResources(input.language,true)}
        }
        when(lookupStage?.phase){
            WorkspacePhase.RUNNING->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp)
                Text(t("查詢中","Looking up"),Modifier.weight(1f))
                TextButton(onClick={onCancel(WorkspaceTaskKind.LEXICAL_LOOKUP)}){Text(t("取消","Cancel"))}
            }
            WorkspacePhase.NEEDS_RESOURCES->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                Text(t("查詞等待資源","Lookup awaiting resources"),Modifier.weight(1f))
                TextButton(onClick={onPrepare(plan?.lookupComponents(selected)?.filterValues{it.status==WorkspaceResourceStatus.NEEDS_RESOURCES}?.keys.orEmpty().ifEmpty{setOf(ModelCapability.DICTIONARY)})}){Text(t("準備","Prepare"))}
                TextButton(onClick={onCancel(WorkspaceTaskKind.LEXICAL_LOOKUP)}){Text(t("取消","Cancel"))}
            }
            WorkspacePhase.UNAVAILABLE->Text(t("無相容查詞資源","No compatible lookup resource"),style=MaterialTheme.typography.bodySmall)
            WorkspacePhase.FAILED,WorkspacePhase.CANCELLED->TextButton(enabled=enabled,onClick={onOperation(WorkspaceTaskKind.LEXICAL_LOOKUP)}){Text(t("重新查詞","Retry lookup"))}
            else->Unit
        }
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        lookupStage?.result?.takeIf{it.issues.isNotEmpty() && it.completedStages.isNotEmpty()}?.let{partial->
            Text(t("部分查詢完成","Lookup partially completed"),style=MaterialTheme.typography.labelMedium)
            partial.issues.forEach{(stage,message)->Text(stage+" · "+message,color=MaterialTheme.colorScheme.error)}
            TextButton(enabled=enabled,onClick={onOperation(WorkspaceTaskKind.LEXICAL_LOOKUP)}){Text(t("重新查詞","Retry lookup"))}
        }
        result?.let{r->
            if(r.hits.isNotEmpty()){
                Text(t("詞義","Dictionary"),style=MaterialTheme.typography.titleMedium)
                SelectionContainer {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        val entries=remember(r,target){r.dictionaryEntries(target)}
                        for(hit in if(allEntries)entries else entries.take(2)){
                            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.5f))
                            val reading=r.dictionaryReading(hit)
                            Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text(listOfNotNull(hit.entry.word,hit.entry.pos.takeUnless{it.isBlank() || it=="unknown"}).joinToString(" · "),Modifier.weight(1f),style=MaterialTheme.typography.titleSmall)
                                TextButton(enabled=nativeEnabled,onClick={onRead(hit.entry.word)}){Text(if(reading.reading.headwordOnly)t("朗讀原形","Read headword")else t("朗讀","Read aloud"))}
                            }
                            val contextLemma=hit.contextualLemma
                            if(contextLemma!=null){
                                Text(t("原句原形：","Context lemma: ")+hit.surface+" → "+contextLemma.word.lemma,style=MaterialTheme.typography.bodySmall)
                                if(entryDetails){
                                    val source=contextLemma.correction?.evidence?:contextLemma.source
                                    Text(t("原形來源 · ","Lemma source · ")+source.source+" · "+source.revision+" · "+source.license,style=MaterialTheme.typography.labelSmall)
                                }
                            }else if(hit.match==LexicalMatch.INFLECTED){
                                Text(t("詞形：","Form: ")+hit.surface+" · "+hit.morphology.joinToString(", "))
                                if(entryDetails)for(source in hit.lemmaEvidence.map{it.source}.distinct())
                                    Text(t("詞形來源 · ","Form source · ")+source.source+" · "+source.revision+" · "+source.license,style=MaterialTheme.typography.labelSmall)
                            }
                            WorkspacePronunciation(reading.reading,zh)
                            if(entryDetails)for(source in reading.sources.filter{it!=hit.entry.source})
                                Text(t("讀音來源 · ","Pronunciation source · ")+source.source+" · "+source.revision+" · "+source.license,style=MaterialTheme.typography.labelSmall)
                            if(hit.previewDefinition(target).isBlank())Text(t("此詞條尚無釋義","No definition in this entry"),style=MaterialTheme.typography.bodySmall)
                            var more by remember(hit.entry.id,hit.entry.source){mutableStateOf(false)}
                            for((i,sense) in (if(more)hit.entry.senses else hit.entry.senses.take(2)).withIndex()){
                                val definition=sense.definitionTexts(target)
                                if(definition.isNotEmpty())Text("${i+1}. "+definition.joinToString(" · "))
                                if(sense.formOf.isNotEmpty())Text(t("詞形來源：","Form of: ")+sense.formOf.joinToString(", "),style=MaterialTheme.typography.bodySmall)
                                if(sense.tags.isNotEmpty())Text(sense.tags.joinToString(", "),style=MaterialTheme.typography.labelSmall)
                                if(more){
                                    var allExamples by remember(hit.entry.id,hit.entry.source,i){mutableStateOf(false)}
                                    for(example in if(allExamples)sense.examples else sense.examples.take(3))
                                        Text(example.text+if(example.translation.isNullOrBlank())"" else "\n"+example.translation,style=MaterialTheme.typography.bodySmall)
                                    if(sense.examples.size>3)TextButton(onClick={allExamples=!allExamples}){
                                        Text(if(allExamples)t("收合例句","Fewer examples")else t("全部例句","All examples")+" ("+sense.examples.size+")")
                                    }
                                }
                                if(more && sense.synonyms.isNotEmpty())Text(t("同義詞：","Synonyms: ")+sense.synonyms.joinToString(", "),style=MaterialTheme.typography.bodySmall)
                                if(more && sense.antonyms.isNotEmpty())Text(t("反義詞：","Antonyms: ")+sense.antonyms.joinToString(", "),style=MaterialTheme.typography.bodySmall)
                            }
                            val extra=hit.entry.unassignedTranslations.filter{it.language==target}.map{it.text}.distinct()
                            if(hit.entry.senses.size>2 || hit.entry.senses.any{it.examples.isNotEmpty() || it.synonyms.isNotEmpty() || it.antonyms.isNotEmpty()} ||
                                extra.isNotEmpty() || hit.entry.related.isNotEmpty() || hit.entry.etymology!=null)
                                TextButton(onClick={more=!more}){Text(if(more)t("收合","Less")else t("更多釋義與用法","More definitions and usage"))}
                            if(more && extra.isNotEmpty())Text(t("未分義譯詞：","Other translations: ")+extra.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                            if(more && hit.entry.related.isNotEmpty())Text(t("相關詞：","Related words: ")+hit.entry.related.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                            if(more)hit.entry.etymology?.let{Text(t("詞源：","Etymology: ")+it,style=MaterialTheme.typography.bodySmall)}
                            if(entryDetails)Text(hit.entry.source.glossLanguage+" · "+hit.entry.source.source+" · "+hit.entry.source.revision+" · "+hit.entry.source.license,style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                TextButton(onClick={entryDetails=!entryDetails}){Text(if(entryDetails)t("隱藏來源","Hide sources") else t("詞典來源","Dictionary sources"))}
                if(r.hits.size>2)TextButton(onClick={allEntries=!allEntries}){Text(if(allEntries)t("收合詞義","Show fewer")else t("顯示全部詞義","Show all entries")+" ("+r.hits.size+")")}
            }
            if(r.hits.isEmpty() && r.issues.isEmpty() && plan?.availability(WorkspaceTaskKind.DICTIONARY,selected)?.ready!=false)
                Text(t("詞典未收錄此詞","No entry found."),style=MaterialTheme.typography.bodySmall)
            if(r!==lookupStage?.result)r.issues.values.forEach{Text(it,color=MaterialTheme.colorScheme.error)}
        }
        if(forms.isNotEmpty() || current?.lexicalResult(WorkspaceTaskKind.MORPHOLOGY)!=null){
            HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
            Text(t("詞形分析","Morphology"),style=MaterialTheme.typography.titleMedium)
            if(forms.isEmpty())Text(t("未找到詞形","No word forms found"))
            for(form in if(showForms)forms else forms.take(3)){
                Text(form.surface+" → "+form.lemma+" · "+form.features.joinToString(" · "),style=MaterialTheme.typography.bodyMedium)
            }
            FlowRow(Modifier.fillMaxWidth()){
                if(forms.size>3)TextButton(onClick={showForms=!showForms}){Text(if(showForms)t("收合","Less") else t("全部詞形","More forms")+" · "+forms.size)}
                if(forms.isNotEmpty())TextButton(onClick={showSources=!showSources}){Text(t("資料來源","Sources"))}
            }
            if(showSources)for(source in forms.map{it.source}.distinct()){
                Text(source.source+" · "+source.revision+" · "+source.license,style=MaterialTheme.typography.bodySmall)
            }
            for(lemma in (forms.map{it.lemma}+result?.hits.orEmpty().map{it.entry.word}).distinct().take(8)){
                TextButton(enabled=enabled,onClick={paradigmLemma=lemma;formPage=0;onParadigm(lemma,0)}){Text(t("查看完整詞形：","View word forms: ")+lemma)}
            }
        }else if(result?.hits?.isNotEmpty()==true){
            for(lemma in result.hits.map{it.entry.word}.distinct().take(4))
                TextButton(enabled=enabled,onClick={paradigmLemma=lemma;formPage=0;onParadigm(lemma,0)}){Text(t("查看完整詞形：","View word forms: ")+lemma)}
        }
        paradigmLemma?.let{lemma->
            val key=current?.key(WorkspaceTaskKind.MORPHOLOGY)?.let{it.copy(options=it.options.copy(inflectionLemma=lemma,inflectionPage=formPage))}
            val stage=key?.let{current?.operation(it)}
            Text(t("詞形表：","Word-form table: ")+lemma,style=MaterialTheme.typography.titleMedium)
            when(stage?.phase){
                WorkspacePhase.RUNNING->{LinearProgressIndicator(Modifier.fillMaxWidth());TextButton(onClick={onCancelParadigm(lemma,formPage)}){Text(t("取消","Cancel"))}}
                WorkspacePhase.NEEDS_RESOURCES->{TextButton(onClick={onPrepare(setOf(ModelCapability.MORPHOLOGY))}){Text(t("準備詞形資源","Prepare morphology resources"))};TextButton(onClick={onCancelParadigm(lemma,formPage)}){Text(t("取消","Cancel"))}}
                WorkspacePhase.FAILED,WorkspacePhase.UNAVAILABLE->Text(stage.error?:t("無相容資源","Unavailable"),color=MaterialTheme.colorScheme.error)
                else->Unit
            }
            stage?.result?.paradigm?.let{table->
                if(table.forms.isEmpty())Text(t("未找到詞形","No word forms found"))
                for(form in table.forms)Text(form.surface+" · "+form.features.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                if(table.truncated || formPage>0)Row{
                    TextButton(enabled=enabled && formPage>0,onClick={formPage--;onParadigm(lemma,formPage)}){Text(t("上一頁","Previous"))}
                    Text((formPage+1).toString())
                    TextButton(enabled=enabled && table.truncated,onClick={formPage++;onParadigm(lemma,formPage)}){Text(t("下一頁","Next"))}
                }
            }
            TextButton(onClick={paradigmLemma=null}){Text(t("收合詞形表","Hide word forms"))}
        }
        spelling?.let{
            Text(t("拼寫檢查","Spelling"),style=MaterialTheme.typography.titleMedium)
            Text(when(it.status){
                SpellingStatus.ATTESTED->t("詞庫有收錄","Attested in wordlist")
                SpellingStatus.NOT_ATTESTED->t("詞庫未收錄","Not attested in wordlist")
                SpellingStatus.UNKNOWN->t("無法確認拼寫","Spelling unknown")
            },style=MaterialTheme.typography.bodySmall)
        }
        if(suggestions.isNotEmpty()){
            Text(t("替換為","Replace with"),style=MaterialTheme.typography.titleSmall)
            FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingSm)){
                for(candidate in suggestions)SuggestionChip(enabled=enabled,onClick={onCorrection(candidate.word)},label={Text(candidate.word)})
            }
        }
        syntaxStage?.result?.syntax?.let{WorkspaceSyntax(it,zh,input.text,selected,enabled,::openWord)}
        if(canAnalyzeText){
            TextButton(enabled=(showAnalysis || nativeEnabled) && enabled && !analysisBusy,onClick={showAnalysis=!showAnalysis;if(showAnalysis && analysisStage?.phase !in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.NEEDS_RESOURCES))onOperation(WorkspaceTaskKind.TEXT_ANALYSIS)}){Text(if(showAnalysis)t("收合逐詞分析","Hide word analysis") else t("逐詞分析","Word-by-word analysis"))}
            if(showAnalysis){
                val components=plan?.analysisComponents(selected).orEmpty()
                if(analysisStage!=null && analysisStage.phase!=WorkspacePhase.CANCELLED){
                    for((capability,availability) in components){
                        val title=if(capability==ModelCapability.DICTIONARY)t("詞典／逐詞釋義","Dictionary / word meanings")else t("句法","Syntax")
                        when(availability.status){
                            WorkspaceResourceStatus.NEEDS_RESOURCES->Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                                Text(title+" · "+t("尚未安裝","Not installed"),Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                                TextButton(onClick={onPrepare(setOf(capability))}){Text(t("準備資源","Prepare"))}
                            }
                            WorkspaceResourceStatus.UNAVAILABLE->Text(title+" · "+t("無相容資源","Unavailable"),style=MaterialTheme.typography.bodySmall)
                            else->Unit
                        }
                    }
                }
                if(analysisBusy){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton(onClick={onCancel(WorkspaceTaskKind.TEXT_ANALYSIS)}){Text(t("取消","Cancel"))}}
                analysisError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                if(analysisStage?.phase==WorkspacePhase.NEEDS_RESOURCES)TextButton(onClick={onCancel(WorkspaceTaskKind.TEXT_ANALYSIS)}){Text(t("取消待執行","Cancel pending request"))}
                if(analysisStage?.phase in setOf(WorkspacePhase.FAILED,WorkspacePhase.CANCELLED))TextButton(enabled=nativeEnabled,onClick={onOperation(WorkspaceTaskKind.TEXT_ANALYSIS)}){Text(t("重試分析","Retry analysis"))}
                analysis?.let{a->
                    if(syntaxStage?.result?.syntax==null)a.syntax?.let{WorkspaceSyntax(it,zh,input.text,selected,enabled,::openWord)}
                    if(a.tokens.isNotEmpty())Text(t("詞形與詞性候選","Possible lemmas and word classes"),style=MaterialTheme.typography.titleMedium)
                    for(token in a.tokens){
                        Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                TextButton(enabled=enabled,onClick={
                                    WorkspaceSelection.occurrence(input.text,selected,token.start,token.end,token.text)?.let(::openWord)
                                }){Text(token.text,style=MaterialTheme.typography.titleSmall)}
                                val readings=token.pronunciationGroups()
                                readings.forEach{WorkspacePronunciation(it,zh)}
                                if(readings.isEmpty())Text(t("此詞尚無音標資料","No pronunciation data"),style=MaterialTheme.typography.labelSmall)
                                if(!token.known)Text(t("未收錄","Not found"),style=MaterialTheme.typography.bodySmall)
                                for(form in token.morphology.take(4))Text(form.lemma+" · "+form.features.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                for(hit in token.entries.sortedWith(compareBy<LexicalHit>{it.previewDefinition(target).isBlank()}.thenBy{it.entry.source.glossLanguage!=target}).take(2)){
                                    val gloss=hit.previewDefinition(target)
                                    Text(hit.entry.word+" · "+hit.entry.pos+(if(gloss.isBlank())"" else " · "+gloss.take(140)),style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    a.issues.values.forEach{Text(it,color=MaterialTheme.colorScheme.error)}
                }
            }
        }
        if(!explaining && explanationStage?.phase!=WorkspacePhase.NEEDS_RESOURCES && WorkspaceOperationPolicy.withinCurrentLimits(subject,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING))TextButton(enabled=nativeEnabled,onClick={
            onOperation(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)
        }){Text(t("AI 深入理解","AI explanation"))}
        if(explanationStage?.phase==WorkspacePhase.NEEDS_RESOURCES){
            TextButton(onClick={onPrepare(setOf(ModelCapability.LANGUAGE_UNDERSTANDING))}){Text(t("準備 AI 理解模型","Prepare AI explanation model"))}
            TextButton(onClick={onCancel(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)}){Text(t("取消待執行","Cancel pending request"))}
        }
        if(explanationStage?.phase==WorkspacePhase.UNAVAILABLE)Text(t("目前無相容的理解資源","No compatible understanding resource"),style=MaterialTheme.typography.bodySmall)
        if(explaining){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton(onClick={onCancel(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)}){Text(t("取消","Cancel"))}}
        explainError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        explanation?.let{e->
            Text(t("AI 解釋","AI explanation"),style=MaterialTheme.typography.titleMedium)
            if(current?.explanationEvidenceChanged()==true)Text(t("參考資料已更新，可重新生成解釋。","Reference evidence changed. Generate a new explanation if needed."),style=MaterialTheme.typography.bodySmall)
            SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(6.dp)){
                for((title,body) in listOf(t("含義","Meaning") to e.meaning,t("語法","Grammar") to e.grammar,
                    t("語氣","Tone") to e.tone,t("其他表達","Alternative") to e.alternative)){
                    if(body.isNotBlank()){Text(title,style=MaterialTheme.typography.labelMedium);Text(body)}
                }
            }}
            Text(e.source,style=MaterialTheme.typography.labelSmall)
        }
    }
}



/** Source-backed IPA and other transcriptions are selectable text, not model output. */
@Composable
private fun WorkspacePronunciation(reading:LexicalPronunciation,zh:Boolean){
    fun t(a:String,b:String)=if(zh)a else b
    var expanded by remember(reading){mutableStateOf(false)}
    if(reading.lines.isEmpty()){
        Text(t("尚無音標資料","No pronunciation data"),style=MaterialTheme.typography.labelSmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    Text(if(reading.headwordOnly)t("原形音標・","Headword pronunciation · ")+reading.word else t("音標／讀音","Pronunciation"),
        style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
    for(line in if(expanded)reading.lines else reading.lines.take(4))
        Text(line,style=MaterialTheme.typography.bodyMedium)
    if(reading.lines.size>4)TextButton(onClick={expanded=!expanded}){
        Text(if(expanded)t("收合讀音","Fewer readings")else t("全部讀音","All readings")+" ("+reading.lines.size+")")
    }
}

@Composable
private fun WorkspaceSyntax(parsed:SyntaxAnalysis,zh:Boolean,original:String,parent:WorkspacePassage?,enabled:Boolean,
    openWord:(WorkspacePassage)->Unit){
    val offset=parent?.start?:0
    fun t(a:String,b:String)=if(zh)a else b
    Text(t("依存句法","Dependency syntax"),style=MaterialTheme.typography.titleMedium)
    for(sentence in parsed.sentences){
        sentence.text?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
        for(surface in sentence.surfaceTokens.filter{it.wordIds.size>1}){
            val span=surface.range?.let{WorkspaceSelection.occurrence(original,parent,it.start,it.end,surface.form)}
            if(span!=null)TextButton(enabled=enabled,onClick={openWord(span)}){Text(surface.form)}
        }
        for(word in sentence.words){
            val head=if(word.head==0)t("根節點","ROOT")else sentence.words.firstOrNull{it.id==word.head}?.form?:word.head.toString()
            val range=word.range?.let{WorkspaceSelection.occurrence(original,parent,it.start,it.end,word.form)}
            val title=word.form+" · "+word.lemma+" · "+word.upos
            if(range!=null && word.upos!="PUNCT"){
                TextButton(enabled=enabled,onClick={
                    openWord(range)
                }){Text(title,style=MaterialTheme.typography.bodyMedium)}
            }else Text(title,style=MaterialTheme.typography.bodyMedium)
            Text(word.relation+" → "+head,style=MaterialTheme.typography.bodySmall)
            if(word.features.isNotEmpty())Text(word.features.entries.joinToString(" · "){it.key+"="+it.value},style=MaterialTheme.typography.labelSmall)
        }
    }
    if(parsed.corrections.isNotEmpty()){
        var details by remember(parsed){mutableStateOf(false)}
        TextButton(onClick={details=!details}){Text(if(details)t("收合來源","Hide sources")else t("原形來源","Lemma sources"))}
        if(details)for((range,change) in parsed.corrections)
            Text((offset+range.start+1).toString()+" · UDPipe "+change.modelLemma+" → "+change.lemma+" · "+change.evidence.source+" · "+change.evidence.revision+" · "+change.evidence.license,style=MaterialTheme.typography.labelSmall)
    }
    Text("UDPipe · "+parsed.source.license,style=MaterialTheme.typography.labelSmall)
}
