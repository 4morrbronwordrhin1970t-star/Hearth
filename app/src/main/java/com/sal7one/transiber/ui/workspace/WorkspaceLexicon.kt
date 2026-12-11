package com.sal7one.transiber.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.tasks.*
import com.sal7one.transiber.platform.android.resources.ResourceManager
import com.sal7one.transiber.ui.resources.LexiconResources
import com.sal7one.transiber.ui.resources.UnderstandingResources
import com.sal7one.transiber.platform.android.tasks.translation.AndroidUnderstandingTasks
import com.sal7one.hearth.core.registry.ModelCapability
import kotlinx.coroutines.*

@Composable
internal fun WorkspaceLexicon(input:LanguageContent,target:String,translatedText:String,enabled:Boolean,
    handoff:suspend ()->Unit,onCorrection:(String)->Unit){
    val kind=LanguageInputPolicy.classify(input.text)
    if(input.text.isBlank() || kind==LanguageInputKind.LONG_TEXT)return
    val lexical=kind in setOf(LanguageInputKind.WORD,LanguageInputKind.PHRASE)
    val canAnalyzeText=kind!=LanguageInputKind.WORD || (input.language=="zh" && input.text.length>1)
    val context=LocalContext.current
    val manager=remember(context){ResourceManager.get(context)}
    val state by manager.state.collectAsState()
    val installed=state.snapshot?.inventory?.let{inv->
        (inv.installedModels(com.sal7one.hearth.core.registry.ModelCapability.DICTIONARY)+
            inv.installedModels(com.sal7one.hearth.core.registry.ModelCapability.TEXT_ANALYSIS))
            .filter{input.language in it.languages && it.adapter.startsWith("sqlite-")}.map{it.id}.distinct()
    }.orEmpty()
    val syntaxInstalled=state.snapshot?.inventory?.installedModels(ModelCapability.TEXT_ANALYSIS).orEmpty()
        .filter{input.language in it.languages && it.adapter=="udpipe-1.4"}.map{it.id}
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var result by remember(input,target,installed){mutableStateOf<LanguageLookup?>(null)}
    var error by remember(input,target,installed){mutableStateOf<String?>(null)}
    var allEntries by remember(input,target,installed){mutableStateOf(false)}
    var resources by remember(input.language){mutableStateOf(false)}
    var showAnalysis by remember(input,target){mutableStateOf(false)}
    var analysis by remember(input,target,installed){mutableStateOf<LanguageLookup?>(null)}
    var analysisBusy by remember(input,target,installed){mutableStateOf(false)}
    var analysisError by remember(input,target,installed){mutableStateOf<String?>(null)}
    LaunchedEffect(input,target,installed,syntaxInstalled,showAnalysis){
        if(!showAnalysis || (installed.isEmpty() && syntaxInstalled.isEmpty()))return@LaunchedEffect
        analysisBusy=true;analysisError=null
        try{
            if(syntaxInstalled.isNotEmpty())handoff()
            analysis=withContext(Dispatchers.IO){
                suspend fun analyze(reader:LexiconReader?):LanguageLookup {
                    val task=LanguageUnderstandingTask.execute(input,target,reader,includeTextAnalysis=true,
                        analyzeSyntax=if(syntaxInstalled.isNotEmpty()) { content->manager.analyzeSyntax(content) } else null)
                    return if(task.tokens.isEmpty() && input.language=="zh" && reader!=null)
                        task.copy(tokens=LexicalTextAnalysis.analyze(input.language,input.text,reader))else task
                }
                val reader=manager.openLexicon(input.language)
                if(reader==null)analyze(null)else reader.use{analyze(it)}
            }
        }catch(e:CancellationException){throw e}catch(e:Exception){analysisError=e.message?:e.toString()}finally{analysisBusy=false}
    }
    val models=state.snapshot?.inventory?.registry?.supporting(ModelCapability.LANGUAGE_UNDERSTANDING,input.language)
        .orEmpty().filter{target in it.languages && it.runtimeAvailable}
    val ready=models.any{state.snapshot?.inventory?.ready(it)==true}
    var showUnderstandingResources by remember(input,target){mutableStateOf(false)}
    var explainRequested by remember(input,target){mutableStateOf(false)}
    var explanation by remember(input,target){mutableStateOf<LanguageExplanation?>(null)}
    var explainError by remember(input,target){mutableStateOf<String?>(null)}
    var explaining by remember(input,target){mutableStateOf(false)}
    LaunchedEffect(input,target,installed){
        if(!lexical || installed.isEmpty())return@LaunchedEffect
        delay(200)
        try {
            result=withContext(Dispatchers.IO){manager.openLexicon(input.language)?.use{LanguageUnderstandingTask.execute(input,target,it)}}
        }catch(e:CancellationException){throw e}catch(e:Exception){error=e.message?:e.toString()}
    }
    LaunchedEffect(input,target,explainRequested,ready){
        if(!explainRequested || !ready)return@LaunchedEffect
        explaining=true;explainError=null
        try{
            handoff()
            val task=withContext(Dispatchers.IO){
                val translation=translatedText.takeIf{it.isNotBlank()}
                val run:suspend (LanguageContent,String)->LanguageContent={_,_->input.translated(translatedText,target)}
                val execute:suspend (LexiconReader?)->LanguageLookup={reader->
                    LanguageUnderstandingTask.execute(input,target,reader,
                        translate=if(translation!=null)run else null,
                        explainStructured={AndroidUnderstandingTasks.explain(context,it,target)},
                        analyzeSyntax=if(syntaxInstalled.isNotEmpty()) { content->manager.analyzeSyntax(content) } else null)
                }
                val reader=manager.openLexicon(input.language)
                if(reader==null)execute(null)else reader.use{execute(it)}
            }
            explanation=task.structuredExplanation
            explainError=task.issues["understanding"]
        }catch(e:CancellationException){throw e}catch(e:Exception){explainError=e.message?:e.toString()}
        finally{explaining=false;explainRequested=false}
    }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(6.dp)){
        if(lexical){
            TextButton(onClick={resources=!resources}){Text(if(installed.isEmpty())t("準備詞典資源","Prepare dictionary resources") else t("詞典與文字分析資源","Dictionary and analysis resources"))}
            if(resources){LexiconResources(input.language);LexiconResources(input.language,true)}
        }
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        result?.let{r->
            if(r.morphology.isNotEmpty()){
                Text(t("詞形分析","Morphology"),style=MaterialTheme.typography.titleMedium)
                for(form in r.morphology.take(12)){
                    Text(form.surface+" → "+form.lemma+" · "+form.features.joinToString(" · "),style=MaterialTheme.typography.bodyMedium)
                    Text(form.source.source+" · "+form.source.license,style=MaterialTheme.typography.labelSmall)
                }
            }
            if(r.hits.isNotEmpty()){
                Text(t("詞義","Dictionary"),style=MaterialTheme.typography.titleMedium)
                SelectionContainer {
                    Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                        for(hit in if(allEntries)r.hits else r.hits.take(8)){
                            Text(hit.entry.word+" · "+hit.entry.pos,style=MaterialTheme.typography.titleSmall)
                            if(hit.match==LexicalMatch.INFLECTED)Text(t("詞形：","Form: ")+hit.surface+" · "+hit.morphology.joinToString(", "))
                            if(hit.entry.pronunciations.isNotEmpty())Text(hit.entry.pronunciations.joinToString(" · "))
                            for((i,sense) in hit.entry.senses.withIndex()){
                                val meanings=sense.translations.filter{it.language==target}.map{it.text}
                                Text("${i+1}. "+(if(meanings.isEmpty())sense.glosses.joinToString("; ") else meanings.joinToString("；")+" — "+sense.glosses.joinToString("; ")))
                                if(sense.tags.isNotEmpty())Text(sense.tags.joinToString(", "),style=MaterialTheme.typography.labelSmall)
                                for(example in sense.examples.take(3))Text(example.text+if(example.translation.isNullOrBlank())"" else "\n"+example.translation,style=MaterialTheme.typography.bodySmall)
                                if(sense.synonyms.isNotEmpty())Text(t("同義詞：","Synonyms: ")+sense.synonyms.joinToString(", "),style=MaterialTheme.typography.bodySmall)
                                if(sense.antonyms.isNotEmpty())Text(t("反義詞：","Antonyms: ")+sense.antonyms.joinToString(", "),style=MaterialTheme.typography.bodySmall)
                            }
                            Text(hit.entry.source.glossLanguage+" · "+hit.entry.source.source+" · "+hit.entry.source.license,style=MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if(r.hits.size>8)TextButton(onClick={allEntries=!allEntries}){Text(if(allEntries)t("收合詞義","Show fewer")else t("顯示全部詞義","Show all entries")+" ("+r.hits.size+")")}
            }
            if(r.suggestions.isNotEmpty()){
                Text(t("你是否要查詢：","Did you mean:"),style=MaterialTheme.typography.titleSmall)
                for(candidate in r.suggestions)TextButton(onClick={onCorrection(candidate.word)}){Text(candidate.word)}
            }else if(r.hits.isEmpty() && r.morphology.isEmpty() && r.issues.isEmpty())Text(t("詞典未收錄此詞；可繼續普通翻譯。","No dictionary entry; ordinary translation remains available."),style=MaterialTheme.typography.bodySmall)
            r.issues.values.forEach{Text(it,color=MaterialTheme.colorScheme.error)}
        }
        if(canAnalyzeText){
            TextButton(enabled=!analysisBusy,onClick={showAnalysis=!showAnalysis}){Text(t("逐詞分析","Word-by-word analysis"))}
            if(showAnalysis){
                if(installed.isEmpty())LexiconResources(input.language)
                if(syntaxInstalled.isEmpty())LexiconResources(input.language,true)
                if(analysisBusy)LinearProgressIndicator(Modifier.fillMaxWidth())
                analysisError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
                analysis?.let{a->
                    a.syntax?.let{parsed->
                        Text(t("依存句法","Dependency syntax"),style=MaterialTheme.typography.titleMedium)
                        for(sentence in parsed.sentences){
                            sentence.text?.let{Text(it,style=MaterialTheme.typography.titleSmall)}
                            for(word in sentence.words){
                                val head=if(word.head==0)t("根節點","ROOT")else sentence.words[word.head-1].form
                                Column(Modifier.fillMaxWidth().padding(vertical=4.dp)){
                                    Text(word.form+" · "+word.lemma+" · "+word.upos,style=MaterialTheme.typography.bodyMedium)
                                    Text(word.relation+" → "+head,style=MaterialTheme.typography.bodySmall)
                                    if(word.features.isNotEmpty())Text(word.features.entries.joinToString(" · "){it.key+"="+it.value},style=MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        Text("UDPipe · "+parsed.source.license,style=MaterialTheme.typography.labelSmall)
                    }
                    if(a.tokens.isNotEmpty())Text(t("詞形與詞性候選","Possible lemmas and word classes"),style=MaterialTheme.typography.titleMedium)
                    for(token in a.tokens){
                        Surface(color=MaterialTheme.colorScheme.surfaceVariant,shape=MaterialTheme.shapes.small,modifier=Modifier.fillMaxWidth()){
                            Column(Modifier.padding(10.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                Text(token.text,style=MaterialTheme.typography.titleSmall)
                                if(!token.known)Text(t("未收錄","Not found"),style=MaterialTheme.typography.bodySmall)
                                for(form in token.morphology.take(4))Text(form.lemma+" · "+form.features.joinToString(" · "),style=MaterialTheme.typography.bodySmall)
                                for(hit in token.entries.take(2)){
                                    val gloss=hit.entry.senses.firstOrNull()?.glosses.orEmpty().joinToString("; ")
                                    Text(hit.entry.word+" · "+hit.entry.pos+(if(gloss.isBlank())"" else " · "+gloss.take(140)),style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    a.issues.values.forEach{Text(it,color=MaterialTheme.colorScheme.error)}
                }
            }
        }
        TextButton(enabled=enabled && !explaining,onClick={
            if(ready){explainRequested=true;explanation=null}else showUnderstandingResources=!showUnderstandingResources
        }){Text(t("深入理解","Explain meaning"))}
        if(showUnderstandingResources && !ready)UnderstandingResources(input.language,target)
        if(explaining){LinearProgressIndicator(Modifier.fillMaxWidth());TextButton(onClick={explainRequested=false}){Text(t("取消","Cancel"))}}
        explainError?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        explanation?.let{e->
            Text(t("AI 解釋","AI explanation"),style=MaterialTheme.typography.titleMedium)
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

