package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.tasks.dictionary.DictionaryTask
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path

/** Run with locally retained publisher archives. Only one expanded resource is installed at a time. */
fun main(args:Array<String>)=runBlocking{
    val sources=Path.of(args[0])
    val downloaded=Path.of(args[1])
    val temporary=Path.of(args[2])
    val cards=DesktopLanguageResourceFormats.cards().associateBy{it.id}
    var queries=0
    for(pack in LanguageResourceCatalog.packs){
        val directory=Files.createTempDirectory(temporary,"published-language-")
        try{
            val local=listOf(sources.resolve("language-delivery").resolve(pack.filename),
                sources.resolve("language-delivery-v2").resolve(pack.filename)).first{Files.isRegularFile(it)}
            val archive=if(Files.size(downloaded)==pack.bytes && DesktopModelLibrary.digest(downloaded)==pack.sha256)downloaded else local
            val library=DesktopModelLibrary(directory,listOf(cards.getValue(pack.id)))
            val selection=library.importLanguageArchive(pack.id,archive)
            val root=Path.of(selection.modelPath)
            val database=root.resolve(pack.installedSha256+".sqlite")
            val sample=DesktopLanguageDatabase(database).use{db->
                db.query(if(pack.morphology)"SELECT surface FROM morphology LIMIT 1" else "SELECT word FROM entry LIMIT 1").single().single()
            }
            checkNotNull(library.openLanguageResources(pack.language,listOf(selection))).use{reader->
                if(pack.morphology)check(reader.analyze(pack.language,sample).isNotEmpty()){"Morphology query failed: "+pack.filename}
                else check(DictionaryTask.direct(pack.language,sample,reader).isNotEmpty()){"Dictionary query failed: "+pack.filename}
                queries++
            }
            val inventory=DesktopLanguageResources(listOf(cards.getValue(pack.id)),mapOf(pack.id to selection),emptyList(),null).inventory
            check(pack.capabilities.all{cap->inventory.ready(checkNotNull(inventory.registry.find(cap,pack.id)))})
            library.removeLanguageResource(pack.id)
            check(library.installedSelection(pack.id)==null && !Files.exists(database))
            println("PASS "+pack.filename+" install/hash/schema/sample query/removal"+if(archive==downloaded)" (fresh public download)" else "")
        }finally{directory.toFile().deleteRecursively()}
    }
    check(queries==LanguageResourceCatalog.packs.size)
    println("Verified "+queries+" real installed resource queries")
}
