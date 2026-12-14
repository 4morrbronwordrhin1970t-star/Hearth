package com.sal7one.hearth.desktop.data

import com.sal7one.common_jni.syntax.DesktopUdpipe
import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import com.sal7one.hearth.core.tasks.spelling.*
import com.sal7one.hearth.core.tasks.syntax.*
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking

/** Exercise the English language files embedded in the signed trial APK through the host adapters. */
fun main(args:Array<String>)=runBlocking{
    System.setProperty("hearth.native.dir",args[1])
    val root=Files.createTempDirectory(Path.of(args[2]),"hearth-included-")
    try{
        ZipFile(args[0]).use{zip->
            fun unpack(filename:String,bytes:Long,sha:String):Path{
                val entry=checkNotNull(zip.getEntry("assets/hearth-language/"+filename))
                check(entry.size==bytes)
                val path=root.resolve(filename)
                zip.getInputStream(entry).use{Files.copy(it,path)}
                check(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path)).joinToString(""){"%02x".format(it.toInt() and 255)}==sha)
                return path
            }
            val packs=LanguageResourceCatalog.packs.filter{it.language=="en" && zip.getEntry("assets/hearth-language/"+it.filename)!=null}
            check(packs.size==2 && packs.count{it.morphology}==1)
            val library=DesktopModelLibrary(root.resolve("installed"),DesktopLanguageResourceFormats.cards().filter{c->packs.any{it.id==c.id}})
            val selections=packs.map{library.importLanguageArchive(it.id,unpack(it.filename,it.bytes,it.sha256))}
            val pack=SyntaxResourceCatalog.packs.single{it.language=="en"}
            val model=unpack(pack.filename,pack.bytes,pack.sha256)
            val text="The houses are near the other houses."
            val input=LanguageContent("included-en",text,"en",ContentOrigin.TYPED)
            val raw=DesktopUdpipe.analyze(pack,model,input)
            val result=SyntaxTask.execute(input,SyntaxPort{raw})
            val before=raw.sentences.flatMap{it.words}.filter{it.form=="houses"}.map{it.lemma}
            println("Raw EWT lemmas "+before)
            println("TOKENS "+result.sentences.flatMap{it.words}.map{it.lemma})
            val ranges=result.sentences.flatMap{it.surfaceTokens}.filter{it.form=="houses"}.map{checkNotNull(it.range)}
            check(ranges.size==2 && ranges[0].end<ranges[1].start && ranges.all{text.substring(it.start,it.end)=="houses"})
            check(result.sentences.all{it.words.count{w->w.head==0}==1})
            val parsed=result.sentences.flatMap{it.words}.filter{it.form=="houses"}
            check(parsed.map{it.range}==ranges)
            val recognized=parsed.count{it.lemma=="house"}
            println("Syntax task lemma quality: "+recognized+"/2 for houses, expected house")
            check(recognized==2){"English syntax lemma regression"}
            val aligned=SyntaxAlignment.attach(text,raw)
            check(result.sentences.flatMap{it.words}.zip(aligned.sentences.flatMap{it.words}).all{(w,old)->
                w.copy(lemma=old.lemma)==old && (w.lemma==old.lemma || result.corrections[w.range]?.modelLemma==old.lemma)
            })
            check(raw.sentences.flatMap{it.words}.filter{it.form=="houses"}.map{it.lemma}==before)
            println("PASS two houses occurrences, separate ranges "+ranges)
            checkNotNull(library.openLanguageResources("en",selections)).use{reader->
                val combined=LanguageUnderstandingTask.execute(input,"zh",lexicon=reader,includeTextAnalysis=true,analyzeSyntax={raw})
                check(combined.issues.isEmpty() && combined.syntax==result)
                val prompt=UnderstandingPrompt.create(combined,"zh")
                check("houses/house/NOUN" in prompt && "housis" !in prompt)
                println("PASS combined analysis and explanation input")
                val analyzed=combined.tokens.filter{it.text=="houses"}
                check(analyzed.map{SyntaxTextRange(it.start,it.end)}==ranges)
                check(analyzed.all{token->token.morphology.any{it.lemma=="house" && "plural" in it.features}})
                check(analyzed.all{token->token.pronunciationGroups().any{it.lines.isNotEmpty()} &&
                    token.pronunciationGroups().none{it.word=="house" && !it.headwordOnly}})
                println("PASS lexical analysis 2/2 houses → house, IPA "+analyzed.first().pronunciationGroups())
                val ws=LanguageWorkspace()
                val prefix="📚  "
                val whole=input.copy(text=prefix+text+" Next.")
                ws.bind(whole,"zh")
                ws.restoreTranslation(whole,"zh","整篇譯文")
                val parent=WorkspacePassage(prefix.length,prefix.length+text.length)
                ws.selectPassage(parent)
                val task=ws.begin(WorkspaceTaskKind.TEXT_ANALYSIS)
                check(ws.complete(task,combined))
                for((index,range) in ranges.withIndex()){
                    ws.selectPassage(parent)
                    val child=checkNotNull(WorkspaceSelection.occurrence(whole.text,parent,range.start,range.end,"houses"))
                    check(child.start==prefix.length+range.start)
                    ws.selectPassage(child)
                    val context=WorkspaceSelection.evidence(ws.state.value,child)
                    check(context.token?.start==0 && context.token?.end==6)
                    check(context.syntax?.word?.lemma=="house" && context.syntax?.word?.range==range)
                    if(index==1)check(context.syntax?.correction?.modelLemma=="housis")
                    val lookup=ws.execute(ws.begin(WorkspaceTaskKind.DICTIONARY),WorkspacePorts(openIndependent={_,language->library.openLanguageResources(language,selections)}))
                    check(lookup.hits.any{it.entry.word=="house" && it.pronunciationFor("houses").headwordOnly})
                    check(lookup.hits.any{it.entry.word=="houses" && lookup.dictionaryReading(it).reading.lines.isNotEmpty()})
                    val editorLookup=ws.execute(ws.begin(checkNotNull(WorkspaceSelection.recommended(child.text(whole.text)))),
                        WorkspacePorts(openLexicon={language->library.openLanguageResources(language,selections)}))
                    check(editorLookup.contextWord?.word?.range==range)
                    check(editorLookup.contextWord?.word?.lemma=="house")
                    check(editorLookup.hits.any{it.entry.word=="house" && it.pronunciationFor("houses").headwordOnly})
                    check(editorLookup.hits.any{it.entry.word=="houses" && editorLookup.dictionaryReading(it).reading.lines.isNotEmpty()})
                    check(editorLookup.spelling?.status==SpellingStatus.ATTESTED)
                    check(ws.state.value.translation?.text=="整篇譯文")
                }
                check(WorkspaceSelection.recent(ws.state.value).containsAll(ranges.map{WorkspacePassage(prefix.length+it.start,prefix.length+it.end)}))
                println("PASS nested parent, repeated token offsets, retained raw correction, form and headword IPA, full translation")
                val hits=DictionaryTask.direct("en","house",reader)
                check(hits.any{it.entry.senses.any{s->s.glosses.isNotEmpty()}})
                val ipa=hits.filter{it.entry.word=="house"}.flatMap{it.entry.pronunciations}.filter{it.startsWith("IPA")}.distinct()
                check(ipa.isNotEmpty()){"Missing IPA for house"}
                println("PASS house definitions and IPA "+ipa)
                val typo=SpellingTask.assess("en","hosue",reader)
                check(typo.status==SpellingStatus.NOT_ATTESTED && typo.suggestions.any{it.word=="house"})
                check(SpellingTask.assess("en","house",reader).status==SpellingStatus.ATTESTED)
                println("PASS hosue "+typo.status+" "+typo.suggestions.map{it.word})
                val rows=MorphologyTask.execute("en","houses",reader)
                check(rows.any{it.lemma=="house" && "plural" in it.features})
                val full=DictionaryTask.withLemmas("en","houses",reader,DictionaryTask.direct("en","houses",reader),rows)
                val readings=full.map{it.pronunciationFor("houses")}
                check(readings.any{it.word=="house" && it.headwordOnly && it.lines.isNotEmpty()})
                check(readings.none{it.word=="house" && !it.headwordOnly})
                println("PASS plural houses, house readings marked as headword only")
            }
            for(packToRemove in packs){
                library.removeLanguageResource(packToRemove.id)
                check(library.installedSelection(packToRemove.id)==null)
            }
            println("PASS shared installed resource cleanup")

        }
    }finally{root.toFile().deleteRecursively()}
}
