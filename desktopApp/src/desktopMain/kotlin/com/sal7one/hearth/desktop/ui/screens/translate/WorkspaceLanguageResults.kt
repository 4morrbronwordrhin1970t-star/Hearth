package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.registry.ModelCapability
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.ui.theme.HearthTheme

/** Same result ledger as Android. Only rendering and user intent live here. */
@Composable
internal fun WorkspaceLanguageResults(input:LanguageContent,target:String,state:LanguageWorkspaceState,enabled:Boolean,
    onOperation:(WorkspaceTaskKind)->Unit,onCancel:(WorkspaceTaskKind)->Unit,
    onResources:(ModelCapability)->Unit,onCorrection:(String)->Unit){
    val subject=WorkspaceSubject(input,target)
    if(input.text.isBlank() || subject.kind==LanguageInputKind.LONG_TEXT || state.subject!=subject)return
    val colors=HearthTheme.colors
    val lookup=state[WorkspaceTaskKind.LEXICAL_LOOKUP]
    val analysis=state[WorkspaceTaskKind.TEXT_ANALYSIS]
    val explanation=state[WorkspaceTaskKind.LANGUAGE_UNDERSTANDING]
    var expanded by remember(subject){mutableStateOf(false)}
    var allEntries by remember(subject){mutableStateOf(false)}
    val plan=state.resources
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
        if(WorkspaceOperationPolicy.allowed(subject,WorkspaceTaskKind.LEXICAL_LOOKUP)){
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
                Text("Dictionary",style=HearthType.h3,color=colors.text,modifier=Modifier.weight(1f))
                HearthButton(if(plan?.installedLexical.isNullOrEmpty())"Prepare dictionary" else "Resources",
                    {onResources(ModelCapability.DICTIONARY)},tone=ButtonTone.Ghost,size=ButtonSize.Small)
            }
            status(WorkspaceTaskKind.LEXICAL_LOOKUP,lookup,ModelCapability.DICTIONARY)
            lookup?.result?.let{r->
                SelectionContainer{Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
                    r.morphology.take(12).forEach{Text(it.surface+" → "+it.lemma+" · "+it.features.joinToString(" · "),style=HearthType.body,color=colors.text)}
                    (if(allEntries)r.hits else r.hits.take(8)).forEach{hit->
                        Text(hit.entry.word+" · "+hit.entry.pos,style=HearthType.rowTitle,color=colors.text)
                        Text(hit.entry.pronunciations.joinToString(" · "),style=HearthType.small,color=colors.muted)
                        for(sense in hit.entry.senses){
                            val terms=sense.translations.filter{it.language==target}.map{it.text}
                            Text((terms+sense.glosses).distinct().joinToString(" · "),style=HearthType.body,color=colors.text)
                            sense.examples.take(3).forEach{Text(it.text+if(it.translation.isNullOrBlank())"" else "\n"+it.translation,style=HearthType.small,color=colors.muted)}
                        }
                        Text(hit.entry.source.source+" · "+hit.entry.source.license,style=HearthType.small,color=colors.muted)
                    }
                    if(r.hits.isEmpty() && r.morphology.isEmpty() && r.suggestions.isEmpty() && r.issues.isEmpty())
                        Text("No dictionary entry; ordinary translation remains available.",style=HearthType.small,color=colors.muted)
                }}
                if(r.hits.size>8)HearthButton(if(allEntries)"Show fewer" else "Show all entries",{allEntries=!allEntries},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                r.suggestions.forEach{candidate->HearthButton("Did you mean: "+candidate.word,{onCorrection(candidate.word)},size=ButtonSize.Small,tone=ButtonTone.Ghost)}
                r.issues.values.forEach{Text(it,style=HearthType.small,color=colors.warn)}
            }
        }
        if(WorkspaceOperationPolicy.allowed(subject,WorkspaceTaskKind.TEXT_ANALYSIS)){
            HearthButton(if(expanded)"Hide word analysis" else "Word-by-word analysis",{
                expanded=!expanded
                if(expanded && analysis?.phase!=WorkspacePhase.COMPLETE && analysis?.phase!=WorkspacePhase.RUNNING)
                    onOperation(WorkspaceTaskKind.TEXT_ANALYSIS)
            },enabled=enabled,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            if(expanded){
                status(WorkspaceTaskKind.TEXT_ANALYSIS,analysis,ModelCapability.TEXT_ANALYSIS)
                HearthButton("Analysis resources",{onResources(ModelCapability.TEXT_ANALYSIS)},size=ButtonSize.Small,tone=ButtonTone.Ghost)
                analysis?.result?.let{r->
                    r.tokens.forEach{token->
                        Text(token.text,style=HearthType.rowTitle,color=colors.text)
                        token.morphology.take(4).forEach{Text(it.lemma+" · "+it.features.joinToString(" · "),style=HearthType.small,color=colors.text)}
                        token.entries.take(3).forEach{entry->Text(entry.entry.word+" · "+entry.entry.pos+" · "+entry.entry.senses.firstOrNull()?.glosses.orEmpty().joinToString("; ").take(160),style=HearthType.small,color=colors.text)}
                    }
                    r.syntax?.sentences?.forEach{sentence->sentence.words.forEach{word->
                        Text(word.form+" · "+word.lemma+" · "+word.upos+" · "+word.relation,style=HearthType.small,color=colors.text)
                    }}
                    r.issues.values.forEach{Text(it,style=HearthType.small,color=colors.warn)}
                }
            }
        }
        // This action is driven by verified inventory; an unimplemented runtime is
        // not presented as a working model. When its adapter is filled the same UI works.
        if(WorkspaceOperationPolicy.allowed(subject,WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)){
            HearthButton("Explain meaning",{onOperation(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING)},
                enabled=enabled && explanation?.phase!=WorkspacePhase.RUNNING,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            status(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING,explanation,ModelCapability.LANGUAGE_UNDERSTANDING)
            explanation?.result?.structuredExplanation?.let{e->
                SelectionContainer{Column{listOf(e.meaning,e.grammar,e.tone,e.alternative).filter{it.isNotBlank()}.forEach{Text(it,style=HearthType.body,color=colors.text)}}}
                Text(e.source,style=HearthType.small,color=colors.muted)
            }
        }
    }
}
