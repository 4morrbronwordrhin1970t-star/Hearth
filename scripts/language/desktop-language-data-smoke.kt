package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.hearth.core.workspace.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import com.sal7one.hearth.core.*
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceController
import com.sal7one.hearth.desktop.features.workspace.DesktopWorkspaceTasks
import com.sal7one.hearth.desktop.resources.DesktopModelController
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

/** Run against the original pinned gzip packages, without network or model inference fixtures. */
fun main(args:Array<String>)=runBlocking {
    val cached=args.map(Path::of)
    require(cached.isNotEmpty())
    val root=Files.createTempDirectory("hearth-language-data-smoke-")
    try{
        val library=DesktopModelLibrary(root)
        val packs=LanguageResourceCatalog.packs.filter{it.filename in setOf("fr-zh-20261102.sqlite.gz","fr-unimorph-f672f8cc.sqlite.gz","fr-lexique383.sqlite.gz")}
        check(packs.size==3)
        val selected=linkedMapOf<String,com.sal7one.hearth.core.EngineSelection>()
        for(pack in packs){
            val input=cached.map{it.resolve(pack.filename)}.first(Files::isRegularFile)
            check(Files.size(input)==pack.bytes && DesktopModelLibrary.digest(input)==pack.sha256)
            val folder=root.resolve("models").resolve(pack.id)
            Files.createDirectories(folder)
            Files.copy(input,folder.resolve(pack.filename),StandardCopyOption.REPLACE_EXISTING)
            // Existing downloader sees a verified cached transfer, installs it and never goes online.
            selected[pack.id]=library.download(pack.id)
            val installed=folder.resolve(pack.installedSha256+".sqlite")
            check(Files.size(installed)==pack.installedBytes && DesktopModelLibrary.digest(installed)==pack.installedSha256)
            check(!Files.exists(folder.resolve(pack.filename)))
        }
        library.refresh()
        val inventory=DesktopCapabilityInventory.build(library.catalog,selected,emptyList())
        val subject=WorkspaceSubject(LanguageContent("real-fr","chevaux","fr",ContentOrigin.TYPED),"zh")
        val plan=WorkspaceResourcePlan(inventory,subject)
        check(plan.installedLexical==selected.keys)
        check(plan.availability(WorkspaceTaskKind.LEXICAL_LOOKUP).ready)
        val workspace=LanguageWorkspace()
        workspace.bind(subject.original,subject.target)
        val ports=WorkspacePorts(openLexicon={language->library.openLanguageResources(language,selected.values.toList())},resources=plan)
        val r=workspace.execute(workspace.begin(WorkspaceTaskKind.LEXICAL_LOOKUP),ports)
        check(r.morphology.any{it.lemma=="cheval"}){"Missing real French inflection"}
        check(r.hits.any{it.entry.word=="cheval" && it.entry.senses.isNotEmpty()}){"Missing real French dictionary sense"}
        check(workspace.state.value[WorkspaceTaskKind.LEXICAL_LOOKUP]?.phase==WorkspacePhase.COMPLETE)
        println("REAL FR lookup: "+r.hits.filter{it.entry.word=="cheval"}.take(1).flatMap{it.entry.senses}.take(2).flatMap{it.glosses})
        println("REAL FR morphology: "+r.morphology.filter{it.lemma=="cheval"}.take(2).map{it.features})
        val next=subject.original.copy(id="phrase",text="Les chevaux courent.")
        workspace.bind(next,"zh")
        val nextPlan=WorkspaceResourcePlan(inventory,WorkspaceSubject(next,"zh"))
        val analysis=workspace.execute(workspace.begin(WorkspaceTaskKind.TEXT_ANALYSIS),ports.copy(resources=nextPlan))
        check(analysis.tokens.any{it.text.equals("chevaux",true) && it.morphology.any{m->m.lemma=="cheval"}})
        check(analysis.tokens.any{it.text.equals("courent",true) && it.morphology.any{m->m.lemma=="courir"}})
        println("REAL FR phrase: "+analysis.tokens.map{it.text to it.morphology.map{m->m.lemma}.distinct()})
        val wrong=subject.original.copy(id="typo",text="chevau")
        workspace.bind(wrong,"zh")
        val typo=workspace.execute(workspace.begin(WorkspaceTaskKind.LEXICAL_LOOKUP),ports.copy(resources=WorkspaceResourcePlan(inventory,WorkspaceSubject(wrong,"zh"))))
        check(typo.suggestions.isNotEmpty() || typo.hits.isNotEmpty() || typo.morphology.isNotEmpty())
        println("REAL FR spelling: "+typo.suggestions.map{it.word})
        // Exercise the actual desktop controllers with the very same installed data.
        val pipeline=object:PipelineService{
            override fun capabilities()=emptyList<EngineDescriptor>()
            override fun start(request:PipelineRequest):PipelineSession=error("A dictionary task must not start translation")
        }
        val config=PipelineConfig(sourceLanguage="fr",targetLanguage="zh")
        val controller=DesktopWorkspaceController(pipeline,MutableStateFlow(config),root,this,
            persist={},putSecret={_,_->},removeSecret={},exportSetup={},importSetup={})
        val models=DesktopModelController(library,this,{error(it)})
        try{
            val tasks=DesktopWorkspaceTasks(controller,models)
            controller.bindContent(subject.original,"zh")
            val resources=models.languageResources(config,controller.capabilities)
            tasks.updateLanguageResources(subject.original,"zh",resources.inventory)
            val automatic=withTimeout(5000){controller.languageState.first{
                it[WorkspaceTaskKind.LEXICAL_LOOKUP]?.phase==WorkspacePhase.COMPLETE
            }}
            check(automatic[WorkspaceTaskKind.LEXICAL_LOOKUP]?.result?.hits?.any{it.entry.word=="cheval"}==true)
            check(automatic.translation==null)
            controller.bindContent(next,"zh")
            tasks.updateLanguageResources(next,"zh",resources.inventory)
            tasks.requestLanguageOperation(next,"zh",WorkspaceTaskKind.TEXT_ANALYSIS,resources.inventory)
            val analyzed=withTimeout(5000){controller.languageState.first{it[WorkspaceTaskKind.TEXT_ANALYSIS]?.phase==WorkspacePhase.COMPLETE}}
            check(analyzed[WorkspaceTaskKind.TEXT_ANALYSIS]?.result?.tokens?.any{it.text=="chevaux"}==true)
            println("Actual desktop workspace automatic lookup and explicit analysis: PASS")
        }finally{controller.close();models.close()}
        // Runtime must not continue to trust a modified database after its successful scan.
        val pack=packs.first{!it.morphology}
        val file=root.resolve("models").resolve(pack.id).resolve(pack.installedSha256+".sqlite")
        java.io.RandomAccessFile(file.toFile(),"rw").use{it.seek(0);it.writeByte(0)}
        check(runCatching{library.openLanguageResources("fr",selected.values.toList())}.isFailure)
        // The same publisher archive is importable offline; removing it must
        // affect only the managed resource, not the original downloaded file.
        val originalFile=cached.map{it.resolve(pack.filename)}.first(Files::isRegularFile)
        library.removeLanguageResource(pack.id)
        check(library.installedSelection(pack.id)==null)
        check(!Files.exists(file))
        check(Files.size(originalFile)==pack.bytes)
        val imported=library.importLanguageArchive(pack.id,originalFile)
        check(library.installedSelection(pack.id)==imported)
        library.openLanguageResources("fr",listOf(imported))!!.use{reader->
            check(reader.lookup("fr","cheval").isNotEmpty())
        }
        library.downloads.imported(pack.id,originalFile)
        library.removeLanguageResource(pack.id)
        check(pack.id !in library.downloads.state.value.imports)
        check(Files.exists(originalFile))
        println("Pinned install, shared lookup/morphology/analysis/spelling, modified-file rejection, local import, removal and external-file preservation: PASS")
    }finally{root.toFile().deleteRecursively()}
}
