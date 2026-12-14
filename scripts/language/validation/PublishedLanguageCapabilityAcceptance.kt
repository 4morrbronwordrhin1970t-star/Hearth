package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.spelling.*
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/** Real published databases, fixed linguistic examples, not generated expected answers. */
fun main(args:Array<String>)=runBlocking{
    val sources=Path.of(args[0])
    val temporary=Path.of(args[1])
    val cards=DesktopLanguageResourceFormats.cards().associateBy{it.id}
    data class Word(val lang:String,val word:String,val filename:String,val typo:String?=null)
    val words=listOf(
        Word("en","house","en-simple-20261102.sqlite.gz","hosue"),
        Word("zh","你好","zh-cedict-20261211.sqlite.gz","你号"),
        Word("es","agua","es-zh-20261102.sqlite.gz","agau"),
        Word("fr","manger","fr-zh-traditional-20261102.sqlite.gz","magner"),
        Word("it","parlare","it-zh-traditional-20261102.sqlite.gz","paralre"),
        Word("pt","falar","pt-zh-20261102.sqlite.gz","falra"),
        Word("de","gut","de-zh-20261102.sqlite.gz","gutt"),
        Word("ro","casă","ro-zh-traditional-20261102.sqlite.gz","casa"),
        Word("la","amo","la-zh-20261102.sqlite.gz","amoo")
    )
    data class Form(val lang:String,val surface:String,val lemma:String,val filename:String)
    val forms=listOf(
        Form("en","houses","house","en-unimorph-66e0e9e8.sqlite.gz"),
        Form("es","hablamos","hablar","es-unimorph-b9655efb.sqlite.gz"),
        Form("fr","mangeons","manger","fr-lexique383.sqlite.gz"),
        Form("it","andammo","andare","it-unimorph-fa2cc6ce.sqlite.gz"),
        Form("pt","falamos","falar","pt-unimorph-fc2778e0.sqlite.gz"),
        Form("de","ging","gehen","de-unimorph-d226d211.sqlite.gz"),
        Form("ro","eram","fi","ro-unimorph-0910e785.sqlite.gz"),
        Form("ca","parlem","parlar","ca-unimorph-5fe904e0.sqlite.gz"),
        Form("la","rosārum","rosa","la-unimorph-unmarked-050924c9.sqlite.gz")
    )
    suspend fun usePack(filename:String,run:suspend (LexiconReader)->Unit){
        val pack=LanguageResourceCatalog.packs.single{it.filename==filename}
        val root=Files.createTempDirectory(temporary,"language-capability-")
        try{
            val archive=listOf(sources.resolve("language-delivery").resolve(filename),sources.resolve("language-delivery-v2").resolve(filename))
                .first{Files.isRegularFile(it)}
            val library=DesktopModelLibrary(root,listOf(cards.getValue(pack.id)))
            val selection=library.importLanguageArchive(pack.id,archive)
            checkNotNull(library.openLanguageResources(pack.language,listOf(selection))).use{run(it)}
        }finally{root.toFile().deleteRecursively()}
    }
    for(w in words)usePack(w.filename){reader->
        val hits=DictionaryTask.direct(w.lang,w.word,reader)
        check(hits.isNotEmpty() && hits.any{it.entry.senses.any{s->s.glosses.isNotEmpty()}}){"Dictionary: "+w}
        check(SpellingTask.assess(w.lang,w.word,reader).status==SpellingStatus.ATTESTED)
        val typo=w.typo?.let{SpellingTask.assess(w.lang,it,reader)}
        println("DICTIONARY "+w.lang+" "+w.word+" "+hits.size+" entries; spelling "+typo?.word+" "+typo?.status+" "+typo?.suggestions?.map{it.word})
        if(w.lang in setOf("en","es","fr","it","pt"))check(typo?.suggestions?.any{it.word==w.word}==true){"Correction missing: "+w}
        if(w.lang=="en")check(hits.any{it.entry.pronunciations.any{line->line.startsWith("IPA")}}){"Missing existing IPA"}
        if(w.lang=="zh")check(hits.any{it.entry.pronunciations.any{line->line.startsWith("Pinyin")}}){"Missing existing pinyin"}
        println("PRONUNCIATION "+w.lang+" "+w.word+" "+hits.flatMap{it.entry.pronunciations}.distinct().take(4))
        if(w.lang=="en"){
            val twoExtra=SpellingTask.assess("en","houxxse",reader)
            check(twoExtra.suggestions.any{it.word=="house"}){"Two-extra-letter correction missing: "+twoExtra.suggestions}
            println("SPELLING en houxxse -> "+twoExtra.suggestions.map{it.word})
        }
    }
    usePack("zh-zh-20261102.sqlite.gz"){reader->
        val hits=DictionaryTask.direct("zh","日本",reader)
        val readings=hits.flatMap{it.entry.pronunciations}
        check(readings.any{it.startsWith("Pinyin") && "Mandarin" in it})
        check(readings.any{it.startsWith("Bopomofo") && "Mandarin" in it})
        check(readings.any{it.startsWith("Jyutping") && "Cantonese" in it})
        println("PRONUNCIATION zh labelled Mandarin and Cantonese source readings retained")
    }
    // Catalan: select an actually present ordinary lemma from the verified word table;
    // the separately fixed common-word gaps below are never counted as successes.
    usePack("ca-zh-20261102.sqlite.gz"){reader->
        val candidates=listOf("tenir","terra","boca","serpent","quatre","dent")
        val word=candidates.firstOrNull{DictionaryTask.direct("ca",it,reader).isNotEmpty()}?:error("No Catalan sample")
        check(SpellingTask.assess("ca",word,reader).status==SpellingStatus.ATTESTED)
        println("DICTIONARY ca "+word+" attested")
    }
    for(f in forms)usePack(f.filename){reader->
        val hits=MorphologyTask.execute(f.lang,f.surface,reader)
        check(hits.any{it.lemma==f.lemma}){"Missing form "+f}
        val paradigm=MorphologyTask.paradigm(f.lang,f.lemma,reader)
        check(paradigm.forms.size>1 && paradigm.forms.all{it.lemma==f.lemma}){"Missing paradigm "+f}
        if(f.lang=="es"){
            val rows=paradigm.forms.toMutableList()
            var current=paradigm
            var page=0
            while(current.truncated){
                check(++page<30)
                current=MorphologyTask.paradigm(f.lang,f.lemma,reader,page=page)
                check(current.forms.isNotEmpty() && current.forms.none{it in rows})
                rows+=current.forms
            }
            check(rows.size>120 && rows.any{it.surface==f.surface})
            println("FULL PARADIGM "+f.lemma+" "+rows.size+" rows, "+(page+1)+" pages")
        }
        println("MORPHOLOGY "+f.lang+" "+f.surface+" → "+f.lemma+" "+hits.filter{it.lemma==f.lemma}.map{it.features}+" paradigm "+paradigm.forms.size)
    }
    for((lang,phrase,file) in listOf(Triple("en","in spite of","en-simple-20261102.sqlite.gz"),
        Triple("fr","tout à fait","fr-zh-traditional-20261102.sqlite.gz"),Triple("it","per favore","it-zh-traditional-20261102.sqlite.gz"),
        Triple("ro","bună ziua","ro-zh-20261102.sqlite.gz"))){
        usePack(file){reader->
            val hits=DictionaryTask.direct(lang,phrase,reader)
            check(hits.isNotEmpty())
            println("PHRASE "+lang+" "+phrase+" "+hits.size+" whole-phrase entries")
        }
    }
    for((lang,word,file) in listOf(Triple("es","hablar","es-zh-20261102.sqlite.gz"),
        Triple("ca","casa","ca-zh-20261102.sqlite.gz"),Triple("de","Haus","de-zh-20261102.sqlite.gz"))){
        usePack(file){reader->
            val hits=DictionaryTask.direct(lang,word,reader)
            println("COVERAGE "+lang+" "+word+" "+hits.size+" dictionary hits")
        }
    }
    println("Real dictionary / spelling / morphology / phrase acceptance completed")
}
