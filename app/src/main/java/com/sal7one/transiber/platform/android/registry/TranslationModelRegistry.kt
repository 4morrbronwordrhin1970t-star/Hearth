package com.sal7one.transiber.platform.android.registry

import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels
import com.sal7one.transiber.platform.android.resources.translation.MarianPackage

import com.sal7one.common_jni.translation.TranslationLanguages

import android.content.Context
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.*
import com.sal7one.hearth.core.OfflineTranslationRoutes as Routes
import com.sal7one.hearth.core.modules.StarterModels
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.ResourceInventory
import com.sal7one.hearth.core.routing.CapabilityRouter
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAsset
import com.sal7one.transiber.platform.android.resources.downloads.starterDownloadAsset
import com.sal7one.transiber.platform.android.resources.downloads.DownloadSpec
import java.io.File

/**
 * Composition root for offline text engines. One registration supplies capability,
 * transfer identity, installed-state probe and runtime factory to all workspaces.
 * Imported manifests enter via the same adapters as publisher-pinned models.
 */
internal object TranslationModelRegistry {
    enum class Backend { CT2, MARIAN, GGUF }
    data class Transfer(val asset: DownloadAsset, val filename: String) {
        val spec get() = DownloadSpec.parse(asset.url,filename)
    }
    data class Registration(
        val route: Routes.Model, val backend: Backend, val label: String,
        val transfers: List<Transfer>,
        val installed: (Context) -> Boolean,
        val open: (Context, TranslationAcceleration, String) -> CancellableTextTranslator,
        val source: String? = null, val license: String? = null, val revision: String? = null,
        val installation:ModelInstallContract?=null,
    ) {
        val id get() = route.id
        val bytes get() = transfers.distinctBy { it.asset.id }.sumOf { it.asset.bytes }
    }
    private fun starter(part: StarterModels.Part) = Transfer(
        starterDownloadAsset(part),part.name)
    private fun ct2(spec: Ct2ModelSpec): Registration {
        val route = Routes.Model(spec.id,spec.sources,spec.targets,
            spec.directions.map { Routes.Direction(it.source,it.target) }.toSet())
        val transfers = StarterModels.parts.firstOrNull { it.id == spec.id }?.let { listOf(starter(it)) }
            ?: Ct2Package.parts(spec).map { Transfer(it.asset(),it.downloadName) }
        return Registration(route,Backend.CT2,spec.selectionLabel,transfers,
            { context -> Ct2Package.runtimeSupported() && Ct2Package.installed(context,spec) },
            { context,_,dialect -> Ct2Package.requireRuntime(context)
                Ct2TranslationSession.open(Ct2Package.directory(context,spec),spec,dialect) },
            spec.localModule?.origin ?: spec.modelCard,spec.license,
            spec.files.map{it.revision}.distinct().singleOrNull()?.takeIf{it.isNotBlank()},
            ModelInstallContract(spec.localModule?.adapter ?: "ct2-tokenizer-${spec.tokenizerMode}",
                manifestName=if(spec.localModule!=null)"hearth-translation.json" else null,
                files=spec.files.map{ModelFileRequirement(it.name,it.bytes,it.sha256)}))
    }
    private fun gguf(spec: TranslationModelSpec): Registration {
        val route = Routes.Model(spec.id,spec.sourceLanguages,spec.targetLanguages,
            spec.directions.map { Routes.Direction(it.source,it.target) }.toSet())
        return Registration(route,Backend.GGUF,spec.label,
            if(spec.localModule==null) listOf(Transfer(DownloadAsset(spec.id,spec.url,spec.bytes,spec.sha256,spec.bytes),spec.fileName)) else emptyList(),
            { context -> LocalTranslationModels(File(context.filesDir,"translation-models")).installed(spec) },
            { context,acceleration,_ -> LocalTranslationSession.open(
                LocalTranslationModels(File(context.filesDir,"translation-models")).file(spec),
                spec,acceleration,File(context.cacheDir,"translation-opencl")) },
            spec.localModule?.origin ?: "https://huggingface.co/${spec.repo}",spec.license,spec.revision.takeIf{it.isNotBlank()},
            ModelInstallContract(spec.localModule?.adapter ?: "gguf-prompt-${spec.promptMode}",
                manifestName=if(spec.localModule!=null)"hearth-translation.json" else null,
                files=spec.localModule?.files?.map{ModelFileRequirement(it.name,it.bytes,it.sha256)}
                    ?:listOf(ModelFileRequirement(spec.fileName,spec.bytes,spec.sha256))))
    }
    private fun marianLabel(pair: MarianPackage.Pair): String =
        "Marian / OPUS-MT · ${TranslationLanguages.label(pair.source)} → ${TranslationLanguages.label(pair.target)} · ${pair.downloadBytes / 1_048_576} MiB"
    private fun marian(pair: MarianPackage.Pair) = Registration(
        Routes.Model(pair.id,setOf(pair.source),setOf(pair.target)),Backend.MARIAN,marianLabel(pair),
        pair.parts.map { Transfer(it.asset(),it.downloadName) },
        { context -> MarianPackage.installed(context,pair)?.let { row ->
            row.isValid && pair.parts.all { part -> File(row.path,part.fileName).let { it.isFile && it.length()==part.bytes } }
        } == true },
        { context,_,_ -> com.sal7one.common_jni.marian.MarianTranslationSession.open(
            MarianPackage.modelDirectory(context,pair),TranslationDirection(pair.source,pair.target),marianLabel(pair)) },
        pair.modelCard,pair.license,pair.revision,
        ModelInstallContract("marian-onnx",files=pair.parts.map{ModelFileRequirement(it.fileName,it.bytes,it.sha256)},treeSha256=pair.treeSha256))
    private val builtIn by lazy {
        Ct2Catalog.models.filter { it.localModule==null }.sortedBy { it.id!=StarterModels.MULTILINGUAL }.map(::ct2) +
            TranslationCatalog.models.filter { it.localModule==null }.map(::gguf) + MarianPackage.pairs.map(::marian)
    }
    // An archive can advertise capabilities before its verified manifest is installed.
    private val announced by lazy {
        StarterModels.parts.mapNotNull { part ->
            val route=part.route ?: return@mapNotNull null
            Registration(route,Backend.CT2,"${part.family} · ${part.source} → ${part.target}",listOf(starter(part)),
                { false }, { _,_,_ -> error("Install ${part.id} before translation") },part.url,
                installation=ModelInstallContract("local-module",manifestName="hearth-translation.json"))
        }
    }
    val downloadable: List<Registration> by lazy {
        (builtIn + announced).filter { it.transfers.isNotEmpty() }.distinctBy { it.id }
    }
    private fun imported() = Ct2Catalog.models.filter { it.localModule!=null }.map(::ct2) +
        TranslationCatalog.models.filter { it.localModule!=null }.map(::gguf)
    fun snapshot(): List<Registration> = (imported() + builtIn + announced).distinctBy { it.id }
    // Keep the existing file-stamp verifier process-owned; previews and execution use
    // the same verification receipts, not a size-only "installed" flag.
    private val verifier=com.sal7one.transiber.platform.android.resources.SetupModelVerifier()
    private fun verified(context:Context,model:Registration):Boolean{
        if(!model.installed(context))return false
        return runCatching{
            when(model.backend){
                Backend.GGUF->{
                    val spec=checkNotNull(TranslationCatalog.models.firstOrNull{it.id==model.id})
                    val file=LocalTranslationModels(File(context.filesDir,"translation-models")).file(spec)
                    check(verifier.inspect(file,spec.sha256).sizeBytes==spec.bytes)
                }
                Backend.CT2->{
                    val spec=checkNotNull(Ct2Catalog.models.firstOrNull{it.id==model.id})
                    val root=Ct2Package.directory(context,spec)
                    for(part in spec.files)check(verifier.inspect(File(root,part.name),part.sha256).sizeBytes==part.bytes)
                }
                Backend.MARIAN->{
                    val pair=MarianPackage.pairs.first{it.id==model.id}
                    verifier.inspect(MarianPackage.modelDirectory(context,pair),pair.treeSha256)
                }
            }
        }.isSuccess
    }
    /** Single projection for the resource browser, installed route lookup and execution. */
    fun inventory(context: Context): ResourceInventory {
        val registrations=snapshot()
        val downloads=downloadable.associateBy{it.id}
        val ready=registrations.filter{verified(context,it)}.map{ModelCapability.TRANSLATION to it.id}.toSet()
        val descriptors=registrations.map{model->
            val assets=downloads[model.id]?.transfers.orEmpty().map{it.asset}.distinctBy{it.id}
            ModelDescriptor(model.id,model.label,ModelCapability.TRANSLATION,model.route.sources+model.route.targets,
                model.backend.name.lowercase(),assets.map{it.id}.toSet(),model.route,
                ModelProvenance(model.source,model.license,model.revision,assets.map{it.pin()},installation=model.installation),
                model.backend!=Backend.CT2 || Ct2Package.runtimeSupported())
        }
        return ResourceInventory(CapabilityRegistry(descriptors,emptyMap(),CatalogResourceVersions.relations(descriptors)),ready,emptyMap())
    }
    fun installed(context: Context, preferred: String = ""): List<Routes.Model> =
        CapabilityRouter(inventory(context)).translationModels(true,preferred)
    fun find(id: String): Registration? = snapshot().firstOrNull { it.id==id }
    fun download(id: String): Registration? = downloadable.firstOrNull { it.id==id }
}
