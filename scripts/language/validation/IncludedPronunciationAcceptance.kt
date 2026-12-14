package com.sal7one.hearth.desktop.data
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipFile
import kotlinx.coroutines.runBlocking

/** Use the actual Android selection plan, then import precisely those dictionaries on the host. */
fun main(args:Array<String>)=runBlocking {
    val packs=LanguageResourceCatalog.packs
    val cards=DesktopLanguageResourceFormats.cards().associateBy{it.id}
    val inventory=ResourceInventory(CapabilityRegistry(packs.flatMap{it.descriptors()}),emptySet(),emptyMap())
    ZipFile(args[0]).use{zip->
        fun bundle(name:String)=zip.getEntry("assets/hearth-language/"+name)
        val included=packs.filter{bundle(it.filename)!=null}.map{it.id}.toSet()
        for((code,word) in listOf("es" to "agua","ca" to "casa","it" to "parlare","pt" to "falar","la" to "amamus","de" to "Haus")){
            val tmp=Files.createTempDirectory(Path.of(args[1]),"hearth-ipa-")
            try{
                val req=LanguagePreparationRequest(code,"zh",setOf(ModelCapability.DICTIONARY))
                val plan=ResourceCoordinator.prepareLanguage(inventory,req,included){id->
                    LanguageResourceCatalog.find(id)?.takeIf{it.downloadable}?.let{ResourceTransfer(id,it.bytes,it.installedBytes)}
                }
                val files=plan.models.map{checkNotNull(LanguageResourceCatalog.find(it.id))}
                check(files.first().glossLanguage=="zh")
                val library=DesktopModelLibrary(tmp.resolve("installed"),files.map{cards.getValue(it.id)})
                val selected=files.map{p->
                    val source=bundle(p.filename)?.let{entry->
                        val dest=tmp.resolve(p.filename)
                        zip.getInputStream(entry).use{Files.copy(it,dest)}
                        dest
                    }?:args.drop(2).map{Path.of(it).resolve(p.filename)}.first{Files.isRegularFile(it)}
                    library.importLanguageArchive(p.id,source)
                }
                checkNotNull(library.openLanguageResources(code,selected.reversed())).use{reader->
                    val input=LanguageContent(code,word,code,ContentOrigin.TYPED)
                    val result=LanguageUnderstandingTask.execute(input,"zh",reader,includeTextAnalysis=true)
                    check(result.issues.isEmpty()){result.issues}
                    val first=result.dictionaryEntries("zh").first()
                    if(code!="la")check(first.entry.source.glossLanguage=="zh")
                    val reading=result.dictionaryReading(first)
                    val ipa=reading.reading.lines
                    println("$code $word first="+first.entry.word+"/"+first.entry.pos+" sources="+reading.sources.map{it.glossLanguage}+" IPA="+ipa)
                    check(!reading.reading.headwordOnly && ipa.any{it.startsWith("IPA")})
                    check(reading.sources.isNotEmpty())
                    val contributors=result.hits.filter{it.entry.source in reading.sources && it.entry.word==first.entry.word &&
                        it.entry.language==code && !it.pronunciationFor(word).headwordOnly}
                    check(ipa.all{line->contributors.any{line in it.entry.pronunciations}})
                    check(contributors.map{it.entry.source}.toSet()==reading.sources.toSet())
                    if(code in setOf("ca","pt")){
                        check(first.entry.pos=="unknown" && first.entry.pronunciations.isEmpty())
                        check(contributors.map{it.entry.pos}.distinct()==listOf(if(code=="ca")"noun" else "verb"))
                    }
                    val tokens=result.tokens.single().pronunciationGroups().filterNot{it.headwordOnly}.flatMap{it.lines}
                    check(ipa.all{it in tokens})
                    for(tag in when(code){"ca"->listOf("Western","Eastern");"pt"->listOf("Brazilian","European");"la"->listOf("clásico","Ecclesiastical");else->emptyList()})
                        check(ipa.any{tag in it})
                }
                for(p in files)library.removeLanguageResource(p.id)
            }finally{tmp.toFile().deleteRecursively()}
        }
        println("PASS planned imports, preferential definitions, readings, attribution and token display")
    }
}
