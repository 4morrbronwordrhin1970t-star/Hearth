package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import com.sal7one.hearth.core.tasks.spelling.*
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/** Import real source editions and test their individual contributions and attribution. */
fun main(args:Array<String>)=runBlocking {
    val folders=args.drop(1).map{Path.of(it)}
    val cards=DesktopLanguageResourceFormats.cards().associateBy{it.id}
    val checks=mapOf("es-zh" to "hablar","ca-zh" to "casa","de-zh" to "Haus","pt-zh" to "falar",
        "es-de" to "agua","ca-de" to "casa","it-es" to "parlare","pt-es" to "falar","la-es" to "amamus")
    val seen=mutableSetOf<String>()
    for(pack in LanguageResourceCatalog.packs){
        val archive=folders.map{it.resolve(pack.filename)}.firstOrNull{Files.isRegularFile(it)}?:continue
        if(pack.downloadable && !pack.filename.startsWith("fr-lexique"))continue
        val code=pack.filename.take(5)
        if(code !in checks && code!="la-de" && code!="fr-le")continue
        if(!pack.downloadable)check(pack.descriptors().all{it.assets.isEmpty() && it.provenance.pins.isEmpty()})
        val root=Files.createTempDirectory(Path.of(args[0]),"hearth-edition-")
        try{
            val library=DesktopModelLibrary(root,listOf(cards.getValue(pack.id)))
            val selection=library.importLanguageArchive(pack.id,archive)
            checkNotNull(library.openLanguageResources(pack.language,listOf(selection))).use{reader->
                if(pack.morphology){
                    val (surface,lemma)=when(code){
                        "fr-le"->"mangeons" to "manger"
                        "la-es"->"amamus" to "amo"
                        else->"amamus" to "amare"
                    }
                    val hits=MorphologyTask.execute(pack.language,surface,reader)
                    check(hits.any{it.lemma==lemma}){hits}
                    val table=MorphologyTask.paradigm(pack.language,lemma,reader)
                    check(table.forms.any{it.surface==surface})
                    if(code=="fr-le")check(table.forms.map{it.surface}.containsAll(listOf("manger","mangeais","mangeront","mangé")))
                    println("PASS ${pack.filename} $surface → $lemma, ${table.forms.size} rows, truncated=${table.truncated}")
                }else{
                    val word=checks.getValue(code)
                    val hits=DictionaryTask.direct(pack.language,word,reader)
                    check(hits.any{it.entry.source.source==pack.source && it.entry.senses.any{s->s.glosses.isNotEmpty()}})
                    check(SpellingTask.assess(pack.language,word,reader).status==SpellingStatus.ATTESTED)
                    if(code in setOf("es-zh","es-de","ca-de","it-es","pt-es")){
                        check(hits.any{!it.entry.etymology.isNullOrBlank()}){"Missing source etymology: $word"}
                        println("PASS $code $word source etymology")
                    }
                    val ipa=hits.flatMap{it.entry.pronunciations}.distinct().filter{it.startsWith("IPA")}
                    if(pack.glossLanguage!="zh" || code in setOf("de-zh","es-zh"))check(ipa.isNotEmpty()){pack.filename}
                    for(label in when(code){
                        "la-es"->listOf("clásico","Ecclesiastical")
                        "pt-es"->listOf("Brazilian","European")
                        "ca-de"->listOf("Eastern","Western")
                        else->emptyList()
                    })check(ipa.any{label in it}){ipa}
                    println("PASS ${pack.filename} $word $ipa")
                }
            }
            library.removeLanguageResource(pack.id)
            check(library.installedSelection(pack.id)==null)
            seen+=pack.filename
        }finally{root.toFile().deleteRecursively()}
    }
    check(seen.size==12){seen}
}
