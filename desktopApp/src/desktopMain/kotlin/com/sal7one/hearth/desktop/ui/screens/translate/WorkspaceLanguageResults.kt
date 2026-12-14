package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.spelling.SpellingStatus
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.ui.theme.HearthTheme

/** Same result ledger as Android. Only rendering and user intent live here. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WorkspaceLanguageResults(input:LanguageContent,target:String,state:LanguageWorkspaceState,enabled:Boolean,
    selectionOptions:WorkspaceOperationOptions,onTranslateSelection:()->Unit,onCancelSelection:()->Unit,
    onOperation:(WorkspaceTaskKind)->Unit,onCancel:(WorkspaceTaskKind)->Unit,
    onResources:(ModelCapability)->Unit,onCorrection:(String)->Unit,onPassage:(WorkspacePassage)->Unit,
    onClearPassage:()->Unit,onParadigm:(String,Int)->Unit,onCancelParadigm:(String,Int)->Unit,onRead:(String)->Unit){
    val subject=WorkspaceSubject(input,target)
    if(input.text.isBlank() || state.subject!=subject)return
    val colors=HearthTheme.colors
    val lookup=state[WorkspaceTaskKind.LEXICAL_LOOKUP]
    val dictionary=state[WorkspaceTaskKind.DICTIONARY]
    val spelling=state[WorkspaceTaskKind.SPELLING]
    val morphology=state[WorkspaceTaskKind.MORPHOLOGY]
    val syntax=state[WorkspaceTaskKind.SYNTAX]
    val analysis=state[WorkspaceTaskKind.TEXT_ANALYSIS]
    val explanation=state[WorkspaceTaskKind.LANGUAGE_UNDERSTANDING]
    val passages=remember(subject){if(subject.kind==LanguageInputKind.LONG_TEXT)WorkspacePassages.split(input.text)else emptyList()}
    val selected=state.passage
    val parent=remember(state,selected){WorkspaceSelection.evidence(state,selected)}
    fun openWord(range:WorkspacePassage){
        onPassage(range)
        val previous=state.operation(state.key(WorkspaceTaskKind.DICTIONARY,range))
        if(previous?.phase !in setOf(WorkspacePhase.COMPLETE,WorkspacePhase.RUNNING,WorkspacePhase.NEEDS_RESOURCES))
            onOperation(WorkspaceTaskKind.DICTIONARY)
    }
    val scoped=WorkspaceSubject(input.copy(text=selected?.text(input.text)?:input.text),target)
    var formPage by remember(input,target,selected){mutableIntStateOf(0)}
    var paradigmLemma by remember(input,target,selected){mutableStateOf<String?>(null)}
    var expanded by remember(subject,selected){mutableStateOf(analysis!=null)}
    LaunchedEffect(analysis?.attempt){if(analysis!=null)expanded=true}
    var allEntries by remember(subject,selected){mutableStateOf(false)}
    val plan=state.resources
    val recent=WorkspaceSelection.recent(state)
    var recentExpanded by remember(input,target){mutableStateOf(false)}
    val subPassages=remember(input,selected){if(selected!=null && scoped.original.text.length>UnderstandingPrompt.MAX_INPUT)WorkspaceSelection.subPassages(input.text,selected)else emptyList()}
    @Composable fun status(kind:WorkspaceTaskKind,stage:WorkspaceOperationState?,capability:ModelCapability){
        if(stage==null)return
        when(stage.phase){
            WorkspacePhase.RUNNING->{LinearProgressIndicator(Modifier.fillMaxWidth());HearthButton("Cancel",{onCancel(kind)},tone=ButtonTone.Ghost,size=ButtonSize.Small)}
            WorkspacePhase.NEEDS_RESOURCES->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                HearthButton("Prepare resources",{onResources(capability)},size=ButtonSize.Small)
                HearthButton("Cancel pending request",{onCancel(kind)},tone=ButtonTone.Ghost,size=ButtonSize.Small)
            }
            WorkspacePhase.UNAVAILABLE->Text("No compatible runtime or resource",style=HearthType.small,color=colors.muted)
            WorkspacePhase.FAILED->{stage.error?.let{Text(it,style=HearthType.small,color=colors.warn)}
                HearthButton("Retry",{onOperation(kind)},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)}
            else->Unit
        }
    }
    HearthCard(Modifier.fillMaxWidth(),padding=16.dp){
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            if(selected!=null)HearthButton("Clear selection",onClearPassage,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            HearthButton("Language resources",{onResources(ModelCapability.DICTIONARY)},size=ButtonSize.Small,tone=ButtonTone.Ghost)
        }
        if(recent.isNotEmpty()){
            HearthButton("Recent selections ("+recent.size+")",{recentExpanded=!recentExpanded},tone=ButtonTone.Ghost,size=ButtonSize.Small)
            if(recentExpanded)for(range in recent)
                HearthButton(range.text(input.text).replace('\n',' ').take(70)+" · "+(range.start+1)+"–"+range.end,{onPassage(range)},enabled=enabled && range!=selected,tone=ButtonTone.Ghost,size=ButtonSize.Small)
        }
        if(passages.isNotEmpty()){
            val index=passages.indexOf(selected)
            Text("Document language analysis",style=HearthType.h3,color=colors.text)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                HearthButton("Previous",{onPassage(passages[index-1])},enabled=enabled && index>0,size=ButtonSize.Small,tone=ButtonTone.Ghost)
                Text(if(index<0)"Not selected"else "${index+1} / ${passages.size}",style=HearthType.small,color=colors.text)
                HearthButton(if(index<0)"First passage"else "Next",{onPassage(passages[index+1])},enabled=enabled && index<passages.lastIndex,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            }
            if(selected==null)return@HearthCard
        }
        if(selected!=null){
            Text("Selection · "+(selected.start+1)+"–"+selected.end,style=HearthType.small,color=colors.muted)
            SelectionContainer{Text(selected.text(input.text),style=HearthType.body,color=colors.text)}
            parent.syntax?.let{ctx->Text(ctx.word.lemma+" · "+ctx.word.upos+" · "+ctx.word.relation+" → "+(ctx.headForm?:"ROOT"),style=HearthType.small,color=colors.muted)}
            HearthButton("Read selection",{onRead(selected.text(input.text))},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            val stage=state.operation(state.key(WorkspaceTaskKind.TRANSLATION,selected).copy(options=selectionOptions))
            if(stage?.phase==WorkspacePhase.RUNNING || stage?.phase==WorkspacePhase.NEEDS_RESOURCES){
                HearthButton("Cancel selection translation",onCancelSelection,size=ButtonSize.Small,tone=ButtonTone.Ghost)
                if(stage.phase==WorkspacePhase.NEEDS_RESOURCES)
                    HearthButton("Prepare translation",{onResources(ModelCapability.TRANSLATION)},size=ButtonSize.Small)
                else LinearProgressIndicator(Modifier.fillMaxWidth())
            }else HearthButton("Translate selection",onTranslateSelection,enabled=enabled,size=ButtonSize.Small)
            stage?.error?.let{Text(it,style=HearthType.small,color=colors.text)}
            stage?.result?.translation?.let{translation->
                Text("Selection translation",style=HearthType.small,color=colors.muted)
                SelectionContainer{Text(translation.text,style=HearthType.body,color=colors.text)}
            }
        }
        var morePassages by remember(input,selected){mutableStateOf(false)}
        if(subPassages.isNotEmpty())HearthButton(if(morePassages)"Hide passages" else "Analyze by passage · "+subPassages.size,{morePassages=!morePassages},size=ButtonSize.Small,tone=ButtonTone.Ghost)
        if(morePassages)for(range in subPassages)HearthButton("Analyze passage: "+range.text(input.text).take(60),{onPassage(range)},enabled=enabled,tone=ButtonTone.Ghost,size=ButtonSize.Small)
        val operations=listOf(
            Triple(WorkspaceTaskKind.DICTIONARY,ModelCapability.DICTIONARY,"Dictionary / IPA"),
            Triple(WorkspaceTaskKind.SPELLING,ModelCapability.SPELLING,"Spelling"),
            Triple(WorkspaceTaskKind.MORPHOLOGY,ModelCapability.MORPHOLOGY,"Word forms"),
            Triple(WorkspaceTaskKind.SYNTAX,ModelCapability.SYNTAX,"Syntax"))
        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
            for((kind,_,title) in operations)if(WorkspaceOperationPolicy.withinCurrentLimits(scoped,kind))
                HearthButton(title,{onOperation(kind)},enabled=enabled && state[kind]?.phase!=WorkspacePhase.RUNNING,size=ButtonSize.Small,tone=ButtonTone.Ghost)
        }
        for((kind,cap,title) in operations)if(state[kind]!=null && state[kind]?.phase!=WorkspacePhase.COMPLETE){
            Text(title,style=HearthType.small,color=colors.muted);status(kind,state[kind],cap)
        }
        var showSources by remember(input,selected){mutableStateOf(false)}
        var showForms by remember(input,selected){mutableStateOf(false)}
        val dictionaryResult=state.lexicalResult(WorkspaceTaskKind.DICTIONARY)
        val hits=dictionaryResult?.hits.orEmpty()
        val morphologyResult=state.lexicalResult(WorkspaceTaskKind.MORPHOLOGY)
        val forms=morphologyResult?.morphology?:parent.token?.morphology.orEmpty()
        if(forms.isNotEmpty() || morphologyResult!=null){
            Text("Morphology",style=HearthType.h3,color=colors.text)
            if(forms.isEmpty())Text("No word forms found",style=HearthType.small,color=colors.muted)
            if(forms.size>3)HearthButton(if(showForms)"Show fewer" else "All forms · "+forms.size,{showForms=!showForms},size=ButtonSize.Small,tone=ButtonTone.Ghost)
            (if(showForms)forms else forms.take(3)).forEach{Text(it.surface+" → "+it.lemma+" · "+it.features.joinToString(" · "),style=HearthType.body,color=colors.text)}
        }
        for(lemma in (forms.map{it.lemma}+hits.map{it.entry.word}).distinct().take(8)){
            HearthButton("View word forms: "+lemma,{paradigmLemma=lemma;formPage=0;onParadigm(lemma,0)},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
        }
        paradigmLemma?.let{lemma->
            val key=state.key(WorkspaceTaskKind.MORPHOLOGY).let{it.copy(options=it.options.copy(inflectionLemma=lemma,inflectionPage=formPage))}
            val stage=state.operation(key)
            Text("Word-form table: "+lemma,style=HearthType.h3,color=colors.text)
            when(stage?.phase){
                WorkspacePhase.RUNNING->{LinearProgressIndicator(Modifier.fillMaxWidth());HearthButton("Cancel",{onCancelParadigm(lemma,formPage)},size=ButtonSize.Small,tone=ButtonTone.Ghost)}
                WorkspacePhase.NEEDS_RESOURCES->{HearthButton("Prepare resources",{onResources(ModelCapability.MORPHOLOGY)},size=ButtonSize.Small);HearthButton("Cancel",{onCancelParadigm(lemma,formPage)},size=ButtonSize.Small,tone=ButtonTone.Ghost)}
                WorkspacePhase.FAILED,WorkspacePhase.UNAVAILABLE->Text(stage.error?:"Unavailable",style=HearthType.small,color=colors.warn)
                else->Unit
            }
            stage?.result?.paradigm?.let{table->
                if(table.forms.isEmpty())Text("No word forms found",style=HearthType.small,color=colors.muted)
                table.forms.forEach{Text(it.surface+" · "+it.features.joinToString(" · "),style=HearthType.small,color=colors.text)}
                if(table.truncated || formPage>0)Row{
                    HearthButton("Previous",{formPage--;onParadigm(lemma,formPage)},enabled=enabled && formPage>0,size=ButtonSize.Small)
                    Text((formPage+1).toString(),color=colors.text)
                    HearthButton("Next",{formPage++;onParadigm(lemma,formPage)},enabled=enabled && table.truncated,size=ButtonSize.Small)
                }
            }
            HearthButton("Hide word forms",{paradigmLemma=null},size=ButtonSize.Small,tone=ButtonTone.Ghost)
        }
        if(WorkspaceOperationPolicy.withinCurrentLimits(scoped,WorkspaceTaskKind.DICTIONARY)){
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Dictionary",style=HearthType.h3,color=colors.text,modifier=Modifier.weight(1f))
                HearthButton(if(plan?.installedLexical.isNullOrEmpty())"Prepare dictionary" else "Resources",
                    {onResources(ModelCapability.DICTIONARY)},tone=ButtonTone.Ghost,size=ButtonSize.Small)
            }
            status(WorkspaceTaskKind.LEXICAL_LOOKUP,lookup,ModelCapability.DICTIONARY)
            lookup?.result?.takeIf{it.issues.isNotEmpty() && it.completedStages.isNotEmpty()}?.let{partial->
                Text("Lookup partially completed",style=HearthType.small,color=colors.warn)
                partial.issues.forEach{(stage,message)->Text(stage+" · "+message,style=HearthType.small,color=colors.warn)}
                HearthButton("Retry lookup",{onOperation(WorkspaceTaskKind.LEXICAL_LOOKUP)},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            }
            dictionaryResult?.let{r->
                SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    val entries=remember(r,target){r.dictionaryEntries(target)}
                    (if(allEntries)entries else entries.take(2)).forEach{hit->
                        val reading=r.dictionaryReading(hit)
                        Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically){
                            Text(listOfNotNull(hit.entry.word,hit.entry.pos.takeUnless{it.isBlank() || it=="unknown"}).joinToString(" · "),Modifier.weight(1f),style=HearthType.rowTitle,color=colors.text)
                            HearthButton(if(reading.reading.headwordOnly)"Read headword" else "Read aloud",{onRead(hit.entry.word)},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
                        }
                        hit.contextualLemma?.let{ctx->
                            Text("Context lemma: "+hit.surface+" → "+ctx.word.lemma,style=HearthType.small,color=colors.muted)
                            if(showSources){
                                val source=ctx.correction?.evidence?:ctx.source
                                Text("Lemma source · "+source.source+" · "+source.revision+" · "+source.license,style=HearthType.small,color=colors.muted)
                            }
                        }
                        if(showSources)for(source in hit.lemmaEvidence.map{it.source}.distinct())
                            Text("Form source · "+source.source+" · "+source.revision+" · "+source.license,style=HearthType.small,color=colors.muted)
                        WorkspacePronunciation(reading.reading)
                        if(showSources)for(source in reading.sources.filter{it!=hit.entry.source})
                            Text("Pronunciation source · "+source.source+" · "+source.revision+" · "+source.license,style=HearthType.small,color=colors.muted)
                        if(hit.previewDefinition(target).isBlank())Text("No definition in this entry",style=HearthType.small,color=colors.muted)
                        for((i,sense) in hit.entry.senses.withIndex()){
                            val definition=sense.definitionTexts(target)
                            if(definition.isNotEmpty())Text(definition.joinToString(" · "),style=HearthType.body,color=colors.text)
                            if(sense.formOf.isNotEmpty())Text("Form of: "+sense.formOf.joinToString(", "),style=HearthType.small,color=colors.muted)
                            if(sense.tags.isNotEmpty())Text(sense.tags.joinToString(", "),style=HearthType.small,color=colors.muted)
                            if(sense.synonyms.isNotEmpty())Text("Synonyms: "+sense.synonyms.joinToString(", "),style=HearthType.small,color=colors.muted)
                            if(sense.antonyms.isNotEmpty())Text("Antonyms: "+sense.antonyms.joinToString(", "),style=HearthType.small,color=colors.muted)
                            var allExamples by remember(hit.entry.id,hit.entry.source,i){mutableStateOf(false)}
                            (if(allExamples)sense.examples else sense.examples.take(3)).forEach{Text(it.text+if(it.translation.isNullOrBlank())"" else "\n"+it.translation,style=HearthType.small,color=colors.muted)}
                            if(sense.examples.size>3)HearthButton(if(allExamples)"Fewer examples" else "All examples ("+sense.examples.size+")",{allExamples=!allExamples},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                        }
                        val extra=hit.entry.unassignedTranslations.filter{it.language==target}.map{it.text}.distinct()
                        if(extra.isNotEmpty())Text("Other translations: "+extra.joinToString(" · "),style=HearthType.small,color=colors.muted)
                        if(hit.entry.related.isNotEmpty())Text("Related words: "+hit.entry.related.joinToString(" · "),style=HearthType.small,color=colors.muted)
                        hit.entry.etymology?.let{Text("Etymology: "+it,style=HearthType.small,color=colors.muted)}
                        if(showSources)Text(hit.entry.source.glossLanguage+" · "+hit.entry.source.source+" · "+hit.entry.source.revision+" · "+hit.entry.source.license,style=HearthType.small,color=colors.muted)
                    }
                    if(r.hits.isEmpty() && r.morphology.isEmpty() && r.suggestions.isEmpty() && r.issues.isEmpty() &&
                        plan?.availability(WorkspaceTaskKind.DICTIONARY,selected)?.ready!=false)
                        Text("No entry found.",style=HearthType.small,color=colors.muted)
                }}
                if(r.hits.isNotEmpty())HearthButton(if(showSources)"Hide sources" else "Dictionary sources",{showSources=!showSources},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                if(r.hits.size>2)HearthButton(if(allEntries)"Show fewer" else "Show all entries",{allEntries=!allEntries},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                if(r!==lookup?.result)r.issues.values.forEach{Text(it,style=HearthType.small,color=colors.warn)}
            }
        }
        val spellingResult=state.lexicalResult(WorkspaceTaskKind.SPELLING)
        spellingResult?.spelling?.let{
            Text("Spelling",style=HearthType.h3,color=colors.text)
            Text(when(it.status){
                SpellingStatus.ATTESTED->"Attested in wordlist"
                SpellingStatus.NOT_ATTESTED->"Not attested in wordlist"
                SpellingStatus.UNKNOWN->"Spelling unknown"
            },style=HearthType.small,color=colors.muted)
        }
        spellingResult?.suggestions.orEmpty().forEach{candidate->HearthButton("Replace with "+candidate.word,{onCorrection(candidate.word)},size=ButtonSize.Small,tone=ButtonTone.Ghost)}
        syntax?.result?.syntax?.let{WorkspaceSyntax(it,input.text,selected,enabled,::openWord)}
        if(scoped.original.text.length<=UnderstandingPrompt.MAX_INPUT && WorkspaceOperationPolicy.withinCurrentLimits(scoped,WorkspaceTaskKind.TEXT_ANALYSIS)){
            HearthButton(if(expanded)"Hide word analysis" else "Word-by-word analysis",{
                expanded=!expanded
                if(expanded && analysis?.phase!=WorkspacePhase.COMPLETE && analysis?.phase!=WorkspacePhase.RUNNING)
                    onOperation(WorkspaceTaskKind.TEXT_ANALYSIS)
            },enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            if(expanded){
                status(WorkspaceTaskKind.TEXT_ANALYSIS,analysis,ModelCapability.TEXT_ANALYSIS)
                if(analysis!=null && analysis.phase!=WorkspacePhase.CANCELLED){
                    for((capability,availability) in plan?.analysisComponents(selected).orEmpty()){
                        val title=if(capability==ModelCapability.DICTIONARY)"Dictionary / word meanings" else "Syntax"
                        when(availability.status){
                            WorkspaceResourceStatus.NEEDS_RESOURCES->Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                Text(title+" · Not installed",style=HearthType.small,color=colors.muted,modifier=Modifier.weight(1f))
                                HearthButton("Prepare",{onResources(capability)},size=ButtonSize.Small)
                            }
                            WorkspaceResourceStatus.UNAVAILABLE->Text(title+" · Unavailable",style=HearthType.small,color=colors.muted)
                            else->Unit
                        }
                    }
                }
                HearthButton("Analysis resources",{onResources(ModelCapability.TEXT_ANALYSIS)},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                analysis?.result?.let{r->
                    r.tokens.forEach{token->
                        HearthButton(token.text,{
                            WorkspaceSelection.occurrence(input.text,selected,token.start,token.end,token.text)?.let(::openWord)
                        },enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
                        val readings=token.pronunciationGroups()
                        readings.forEach{WorkspacePronunciation(it)}
                        if(readings.isEmpty())Text("No pronunciation data",style=HearthType.small,color=colors.muted)
                        token.morphology.take(4).forEach{Text(it.lemma+" · "+it.features.joinToString(" · "),style=HearthType.small,color=colors.text)}
                        token.entries.sortedWith(compareBy<LexicalHit>{it.previewDefinition(target).isBlank()}.thenBy{it.entry.source.glossLanguage!=target}).take(3).forEach{entry->Text(entry.entry.word+" · "+entry.entry.pos+" · "+entry.previewDefinition(target).take(160),style=HearthType.small,color=colors.text)}
                    }
                    if(syntax?.result?.syntax==null)r.syntax?.let{WorkspaceSyntax(it,input.text,selected,enabled,::openWord)}
                    r.issues.values.forEach{Text(it,style=HearthType.small,color=colors.warn)}
                }
            }
        }
        // This action is driven by verified inventory; an unimplemented runtime is
        // not presented as a working model. When its adapter is filled the same UI works.
        if((passages.isEmpty() || selected!=null) && scoped.original.text.length<=UnderstandingPrompt.MAX_INPUT && WorkspaceOperationPolicy.withinCurrentLimits(scoped,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)){
            HearthButton("AI explanation",{onOperation(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)},
                enabled=enabled && explanation?.phase!=WorkspacePhase.RUNNING,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            status(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,explanation,ModelCapability.LANGUAGE_UNDERSTANDING)
            explanation?.result?.structuredExplanation?.let{e->
                if(state.explanationEvidenceChanged())Text("Reference evidence changed. Generate a new explanation if needed.",style=HearthType.small,color=colors.muted)
                SelectionContainer{Column{listOf(e.meaning,e.grammar,e.tone,e.alternative).filter{it.isNotBlank()}.forEach{Text(it,style=HearthType.body,color=colors.text)}}}
                Text("AI explanation · "+e.source,style=HearthType.small,color=colors.muted)
            }
        }
    }
}


@Composable
private fun WorkspacePronunciation(reading:LexicalPronunciation){
    val colors=HearthTheme.colors
    var expanded by remember(reading){mutableStateOf(false)}
    if(reading.lines.isEmpty()){
        Text("No pronunciation data",style=HearthType.small,color=colors.muted)
        return
    }
    Text(if(reading.headwordOnly)"Headword pronunciation · "+reading.word else "Pronunciation",style=HearthType.small,color=colors.muted)
    for(line in if(expanded)reading.lines else reading.lines.take(4))Text(line,style=HearthType.body,color=colors.text)
    if(reading.lines.size>4)HearthButton(if(expanded)"Fewer readings" else "All readings ("+reading.lines.size+")",{expanded=!expanded},tone=ButtonTone.Ghost,size=ButtonSize.Small)
}

@Composable
private fun WorkspaceSyntax(parsed:SyntaxAnalysis,original:String,parent:WorkspacePassage?,enabled:Boolean,
    openWord:(WorkspacePassage)->Unit){
    val offset=parent?.start?:0
    val colors=HearthTheme.colors
    Text("Dependency syntax",style=HearthType.h3,color=colors.text)
    for(sentence in parsed.sentences){
        sentence.text?.let{Text(it,style=HearthType.rowTitle,color=colors.text)}
        for(surface in sentence.surfaceTokens.filter{it.wordIds.size>1}){
            val span=surface.range?.let{WorkspaceSelection.occurrence(original,parent,it.start,it.end,surface.form)}
            if(span!=null)HearthButton(surface.form,{openWord(span)},enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
        }
        for(word in sentence.words){
            val head=if(word.head==0)"ROOT" else sentence.words.firstOrNull{it.id==word.head}?.form?:word.head.toString()
            val range=word.range?.let{WorkspaceSelection.occurrence(original,parent,it.start,it.end,word.form)}
            val title=word.form+" · "+word.lemma+" · "+word.upos
            if(range!=null && word.upos!="PUNCT"){
                HearthButton(title,{
                    openWord(range)
                },enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            }else Text(title,style=HearthType.small,color=colors.text)
            Text(word.relation+" → "+head,style=HearthType.small,color=colors.text)
            if(word.features.isNotEmpty())Text(word.features.entries.joinToString(" · "){it.key+"="+it.value},style=HearthType.small,color=colors.muted)
        }
    }
    if(parsed.corrections.isNotEmpty()){
        var details by remember(parsed){mutableStateOf(false)}
        HearthButton(if(details)"Hide sources" else "Lemma sources",{details=!details},tone=ButtonTone.Ghost,size=ButtonSize.Small)
        if(details)for((range,change) in parsed.corrections)
            Text((offset+range.start+1).toString()+" · UDPipe "+change.modelLemma+" → "+change.lemma+" · "+change.evidence.source+" · "+change.evidence.revision+" · "+change.evidence.license,style=HearthType.small,color=colors.muted)
    }
    Text("UDPipe · "+parsed.source.license,style=HearthType.small,color=colors.muted)
}
