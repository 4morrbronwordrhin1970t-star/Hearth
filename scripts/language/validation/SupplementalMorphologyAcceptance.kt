package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.morphology.MorphologyTask
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/** Actual source-derived packs, installed through the existing pinned resource pipeline.
 * Use the actual production local-import catalog; no remote asset is advertised. */
fun main(args:Array<String>)=runBlocking{
    val archives=Path.of(args[0])
    val cases=listOf(Triple("en","houses","house"),Triple("it","parlo","parlare"))
    for((lang,surface,lemma) in cases){
        val pack=LanguageResourceCatalog.packs.single{it.filename=="$lang-wiktionary-forms-20261102.sqlite.gz"}
        val card=DesktopLanguageResourceFormats.cards().single{it.id==pack.id}
        val root=Files.createTempDirectory(Path.of(args[1]),"supplemental-morphology-")
        try{
            val library=DesktopModelLibrary(root,listOf(card))
            check(!pack.downloadable && pack.descriptors().all{it.assets.isEmpty() && it.provenance.pins.isEmpty()})
            check(runCatching{library.download(pack.id)}.exceptionOrNull()?.message?.contains("no download is available")==true)
            val corrupt=Files.createTempFile(root,"bad-",".gz")
            try{
                Files.copy(archives.resolve(pack.filename),corrupt,java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                java.io.RandomAccessFile(corrupt.toFile(),"rw").use{file->val first=file.read();file.seek(0);file.write(first xor 1)}
                check(runCatching{library.importLanguageArchive(pack.id,corrupt)}.isFailure)
                check(library.installedSelection(pack.id)==null)
            }finally{Files.deleteIfExists(corrupt)}
            val selection=library.importLanguageArchive(pack.id,archives.resolve(pack.filename))
            checkNotNull(library.openLanguageResources(lang,listOf(selection))).use{reader->
                val hits=MorphologyTask.execute(lang,surface,reader).filter{it.lemma==lemma}
                check(hits.isNotEmpty())
                if(lang=="en")check(hits.any{"POS=noun" in it.features && "plural" in it.features})
                if(lang=="it")check(hits.any{it.features.any{f->f.startsWith("source-gloss=parlare")}})
                val paradigm=MorphologyTask.paradigm(lang,lemma,reader)
                check(paradigm.forms.any{it.surface==surface})
                println("PASS $lang $surface -> $lemma: ${hits.map{it.features}}; paradigm ${paradigm.forms.size}")
            }
            check(library.installedSelection(pack.id)!=null)
            library.removeLanguageResource(pack.id)
            check(library.installedSelection(pack.id)==null)
            println("PASS ${pack.filename} verified archive / installation / query / removal")
        }finally{root.toFile().deleteRecursively()}
    }
}
