package com.sal7one.hearth.desktop.data

import com.sal7one.common_jni.syntax.DesktopUdpipe
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.spelling.SpellingStatus
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Actual automatic study-tool selections, installed from the original pinned
 * archives, through the production reader, workspace and native syntax adapter.
 * No generative weights are required. Any attempt to invoke generation fails. */
fun main(args:Array<String>)=runBlocking{
    System.setProperty("hearth.native.dir",args[1])
    data class Sample(val word:String,val typo:String,val form:String?,val lemma:String?,val sentence:String)
    val cases=linkedMapOf(
        "en" to Sample("house","hosue","houses","house","The houses are near the other houses."),
        "zh" to Sample("你好","你号",null,null,"我們正在學習中文。"),
        "es" to Sample("agua","agau","hablamos","hablar","Los niños están corriendo."),
        "fr" to Sample("manger","mangre","mangeons","manger","Les chevaux courent."),
        "it" to Sample("parlare","paralre","parlo","parlare","I bambini stanno correndo."),
        "pt" to Sample("falar","falra","falamos","falar","As crianças correm."),
        "de" to Sample("Haus","Huas","ging","gehen","Die Kinder laufen."),
        "ro" to Sample("casă","casa","eram","fi","Copiii aleargă."),
        "ca" to Sample("casa","csa","parlem","parlar","Els nens corren."),
        "la" to Sample("amamus","amamsu","amamus","amare","Amamus linguam Latinam.")
    )
    val caps=setOf(ModelCapability.DICTIONARY,ModelCapability.SPELLING,ModelCapability.MORPHOLOGY,ModelCapability.SYNTAX)
    val qwen=UnderstandingResource.descriptor(true)
    val descriptors=LanguageResourceCatalog.packs.flatMap{it.descriptors()}+
        SyntaxResourceCatalog.packs.flatMap{it.descriptors(true)}+qwen
    val catalog=CapabilityRegistry(descriptors,LanguageResourceCatalog.requirements,CatalogResourceVersions.relations(descriptors))
    val fresh=ResourceInventory(catalog,emptySet(),emptyMap())
    val cards=DesktopLanguageResourceFormats.cards().associateBy{it.id}
    fun transfer(id:String):ResourceTransfer?=LanguageResourceCatalog.find(id)?.takeIf{it.downloadable}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
        ?:SyntaxResourceCatalog.find(id)?.let{ResourceTransfer(id,it.bytes,it.bytes)}
        ?:if(id==qwen.id)ResourceTransfer(id,UnderstandingResource.bytes,UnderstandingResource.bytes)else null
    var generation=0
    ZipFile(args[0]).use{zip->
        val included=descriptors.map{it.id}.distinct().filter{id->
            val name=LanguageResourceCatalog.find(id)?.filename?:SyntaxResourceCatalog.find(id)?.filename
            name!=null && zip.getEntry("assets/hearth-language/"+name)!=null
        }.toSet()
        for((language,sample) in cases){
            val target=if(language=="zh")"en" else "zh"
            val request=LanguagePreparationRequest(language,target,caps)
            val planned=ResourceCoordinator.prepareLanguage(fresh,request,included,::transfer)
            check(planned.choices.filter{it.status==PreparationStatus.UNAVAILABLE}.map{it.capability}.toSet()==
                if(language=="zh")setOf(ModelCapability.MORPHOLOGY)else emptySet())
            check(planned.models.none{it.id==qwen.id} && qwen.id !in planned.missingAssets)
            val root=Files.createTempDirectory(Path.of(args[2]),"hearth-study-")
            try{
                val ids=planned.models.map{it.id}.toSet()
                val packs=ids.mapNotNull(LanguageResourceCatalog::find)
                val library=DesktopModelLibrary(root.resolve("installed"),packs.map{cards.getValue(it.id)})
                val selections=packs.associate{p->
                    val source=zip.getEntry("assets/hearth-language/"+p.filename)?.let{entry->
                        root.resolve(p.filename).also{dest->zip.getInputStream(entry).use{Files.copy(it,dest)}}
                    }?:args.drop(4).map{Path.of(it).resolve(p.filename)}.first{Files.isRegularFile(it)}
                    val selected=library.importLanguageArchive(p.id,source)
                    check(library.installedSelection(p.id)==selected)
                    p.id to selected
                }
                val syntax=SyntaxResourceCatalog.packs.single{it.language==language}
                check(syntax.id in ids)
                val syntaxPath=Path.of(args[3]).resolve(syntax.filename)
                check(Files.size(syntaxPath)==syntax.bytes)
                check(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(syntaxPath)).joinToString(""){"%02x".format(it.toInt() and 255)}==syntax.sha256)
                // Verified host data/syntax files, plus a simulated installed LLM
                // descriptor to catch accidental use of a generation port.
                val installed=descriptors.filter{it.id in selections.keys || it.id==syntax.id || it.id==qwen.id}.map{it.capability to it.id}.toSet()
                val inventory=fresh.copy(installed=installed)
                val ws=LanguageWorkspace()
                fun subject(text:String)=WorkspaceSubject(LanguageContent("study",text,language,ContentOrigin.TYPED),target)
                suspend fun operation(text:String,kind:WorkspaceTaskKind):LanguageLookup{
                    val s=subject(text)
                    if(ws.state.value.subject!=s)ws.bind(s.original,s.target)
                    val plan=WorkspaceResourcePlan(inventory,s,qwen.id)
                    check(plan.availability(kind).ready){"Not ready $language $kind"}
                    check(WorkspaceTaskKind.LANGUAGE_UNDERSTANDING !in WorkspaceOperationPolicy.automatic(s))
                    val ports=WorkspacePorts(resources=plan,
                        openIndependent={k,lang->library.openLanguageResources(lang,plan.installedFor(k).map(selections::getValue))},
                        openLexicon={lang->library.openLanguageResources(lang,plan.installedLexical.map(selections::getValue))},
                        independentSyntax={content->DesktopUdpipe.analyze(syntax,syntaxPath,content)},
                        syntax={content->DesktopUdpipe.analyze(syntax,syntaxPath,content)},
                        explain={generation++;error("Unexpected LLM invocation")},translate={_,_->error("Unexpected translation invocation")})
                    val result=ws.execute(ws.begin(kind),ports)
                    check(result.issues.isEmpty() && result.structuredExplanation==null){"$language $kind "+result.issues}
                    return result
                }
                val word=operation(sample.word,WorkspaceTaskKind.DICTIONARY)
                val entry=word.dictionaryEntries(target).firstOrNull{it.entry.senses.any{s->s.glosses.isNotEmpty()}}
                    ?:error("No definition $language ${sample.word}")
                val readings=word.dictionaryReading(entry).reading
                check(!readings.headwordOnly && readings.lines.any{it.startsWith(if(language=="zh")"Pinyin" else "IPA")}){"Missing pronunciation $language ${sample.word} $readings"}
                check(operation(sample.word,WorkspaceTaskKind.SPELLING).spelling?.status==SpellingStatus.ATTESTED)
                // Lexique actually contains magner (including a source morphology
                // row). Do not silently call a real source record a misspelling.
                if(language=="fr")check(operation("magner",WorkspaceTaskKind.SPELLING).spelling?.status==SpellingStatus.ATTESTED)
                if(language=="la"){
                    // ammas is one edit from the attested amas, not from amamus.
                    val closer=operation("ammas",WorkspaceTaskKind.SPELLING).spelling!!
                    check(closer.status==SpellingStatus.NOT_ATTESTED && closer.suggestions.firstOrNull()?.word=="amas")
                }
                val typo=operation(sample.typo,WorkspaceTaskKind.SPELLING).spelling!!
                check(typo.status==SpellingStatus.NOT_ATTESTED){"Typo status $language $typo"}
                check(typo.suggestions.any{it.word.equals(sample.word,true)}){"Missing correction $language $typo"}
                if(language=="de")check(typo.suggestions.any{it.word=="Haus"}){"German noun spelling was lowercased: "+typo.suggestions}
                if(sample.form!=null){
                    val morph=operation(sample.form,WorkspaceTaskKind.MORPHOLOGY)
                    check(morph.morphology.any{it.lemma==sample.lemma}){"Missing morphology $language ${morph.morphology}"}
                }else{
                    val plan=WorkspaceResourcePlan(inventory,subject(sample.word))
                    check(plan.availability(WorkspaceTaskKind.MORPHOLOGY).status==WorkspaceResourceStatus.UNAVAILABLE)
                }
                val parsed=operation(sample.sentence,WorkspaceTaskKind.SYNTAX).syntax!!
                check(parsed.sentences.all{s->s.words.count{it.head==0}==1 && s.surfaceTokens.all{t->t.range?.let{sample.sentence.substring(it.start,it.end)==t.form}==true}})
                val combined=operation(sample.sentence,WorkspaceTaskKind.TEXT_ANALYSIS)
                check(combined.syntax==parsed && combined.tokens.isNotEmpty())
                check(generation==0)
                println("PASS $language word=${entry.entry.word} gloss=${entry.entry.source.glossLanguage} readings=${readings.lines.size} correction=${typo.suggestions.map{it.word}} morphology=${sample.lemma?:"not declared"} syntax=${parsed.sentences.sumOf{it.words.size}} LLM calls=$generation")
                for(p in packs){library.removeLanguageResource(p.id);check(library.installedSelection(p.id)==null)}
            }finally{root.toFile().deleteRecursively()}
        }
    }
    println("PASS 10 language study-tool pipelines, zero LLM calls")
}
