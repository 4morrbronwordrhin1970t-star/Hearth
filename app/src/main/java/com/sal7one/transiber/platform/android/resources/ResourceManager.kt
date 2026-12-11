package com.sal7one.transiber.platform.android.resources

import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies
import com.sal7one.transiber.platform.android.registry.ModelRegistry
import com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactCatalog
import com.sal7one.transiber.platform.android.registry.recognition.SpeechCatalogInstallationSnapshot
import com.sal7one.transiber.platform.android.registry.recognition.SpeechCatalogInstallations
import com.sal7one.transiber.platform.android.registry.speech.VoiceCatalog
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAssets
import com.sal7one.transiber.platform.android.resources.downloads.DownloadSpec
import com.sal7one.transiber.platform.android.resources.downloads.FileDownload
import com.sal7one.transiber.platform.android.resources.downloads.FileDownloads
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.recognition.SpeechComponents
import com.sal7one.transiber.platform.android.resources.speech.VoiceModels
import com.sal7one.transiber.platform.android.storage.voice.VoiceGender
import com.sal7one.transiber.platform.android.storage.voice.VoiceSettings

import android.content.Context
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.resources.*
import com.sal7one.transiber.platform.android.registry.TranslationModelRegistry
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModels
import com.sal7one.transiber.platform.android.resources.recognition.captionEngine
import com.sal7one.transiber.platform.android.resources.recognition.label




import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.channels.awaitClose
import android.content.SharedPreferences
import com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage
import com.sal7one.transiber.platform.android.storage.UserPreferences
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Process-owned read model for the resource library and contextual preparation.
 * Catalogues supply descriptors; existing package stores supply readiness.
 * One scanner serves all active subscribers. Nothing in the UI owns a model store.
 */
private fun voiceKey(family:String,voice:String)="$family:$voice"

internal class ResourceManager private constructor(private val context: Context) {
    data class Snapshot(
        val inventory: ResourceInventory,
        val translationAvailable: List<com.sal7one.hearth.core.OfflineTranslationRoutes.Model>,
        val translationInstalled: List<com.sal7one.hearth.core.OfflineTranslationRoutes.Model>,
        val speech: SpeechCatalogInstallationSnapshot,
        val speechBindings: Map<String, SpeechBinding>,
        val downloads: List<FileDownload>,
        val presentAssets: Set<String>,
        val voiceChoices:Map<String,Boolean> = emptyMap(),
    ){
        fun voiceReady(family:String,voice:String)=voiceChoices[voiceKey(family,voice)]==true
    }
    data class SpeechBinding(val engine:com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice,val installedId:String)
    data class State(val snapshot: Snapshot? = null, val error: String? = null)
    private val manager=FileDownloads(context)
    private val lexicons=LexiconStore(context)
    private val syntax=SyntaxModelStore(context)
    suspend fun analyzeSyntax(input:com.sal7one.hearth.core.tasks.LanguageContent)=syntax.analyze(input,verifier)
    fun importLexicon(uri:android.net.Uri):String = lexicons.install(uri).also{invalidate()}.language
    suspend fun importUnderstanding(uri:android.net.Uri,id:String) {
        val spec=checkNotNull(com.sal7one.common_jni.translation.UnderstandingModelCatalog.find(id)){"Unknown understanding model"}
        val job=currentCoroutineContext()
        withContext(Dispatchers.IO){
            val lease=com.sal7one.transiber.platform.android.runtime.LocalWorkGate.acquire("Import understanding model")
            try {
                val store=com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(File(context.filesDir,"translation-models"))
                checkNotNull(context.contentResolver.openInputStream(uri)){"Cannot open model file"}.use{
                    store.import(it,spec){job.ensureActive()}
                }
            }finally{lease.close();invalidate()}
        }
    }
    suspend fun removeLanguageResource(key:ModelKey) = withContext(Dispatchers.IO) {
        val lease=com.sal7one.transiber.platform.android.runtime.LocalWorkGate.acquire("Remove language resource")
        try {
            val snapshot=read()
            val model=checkNotNull(snapshot.inventory.registry.models.firstOrNull{it.id==key.id && it.capability==key.capability}){"Unknown language resource"}
            check(snapshot.downloads.none{it.active && it.modelId in model.assets}){"Cancel the active download before removing this resource"}
            val pack=LanguageResourceCatalog.find(key.id)
            val syntaxPack=SyntaxResourceCatalog.find(key.id)
            val understanding=com.sal7one.common_jni.translation.UnderstandingModelCatalog.find(key.id)
            when {
                key.capability in setOf(ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS) && pack!=null ->
                    lexicons.remove("lexicon-"+pack.installedSha256)
                key.capability==ModelCapability.TEXT_ANALYSIS && syntaxPack!=null -> syntax.remove(syntaxPack)
                key.capability in setOf(ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS) && model.adapter in setOf("sqlite-lexicon","sqlite-morphology") -> lexicons.remove(key.id)
                key.capability==ModelCapability.LANGUAGE_UNDERSTANDING && understanding!=null ->
                    java.nio.file.Files.deleteIfExists(com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(File(context.filesDir,"translation-models")).file(understanding).toPath())
                else -> error("Shared translation weights must be managed in Translation resources")
            }
        } finally {lease.close();invalidate()}
    }
    fun openLexicon(language:String):com.sal7one.hearth.core.tasks.LexiconReader? {
        val candidates=lexicons.installed().flatMap{it.descriptors()}
        val inventory=ResourceInventory(CapabilityRegistry(candidates),candidates.map{it.capability to it.id}.toSet(),emptyMap())
        val router=com.sal7one.hearth.core.routing.CapabilityRouter(inventory)
        val ids=(router.installed(ModelCapability.DICTIONARY,language)+router.installed(ModelCapability.TEXT_ANALYSIS,language)).map{it.id}.distinct()
        return lexicons.open(language,ids)
    }
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.IO)
    private val root=File(context.filesDir,"speech-models")
    private val verifier=SetupModelVerifier()
    private val speechInstallations=SpeechCatalogInstallations(root)
    private val ocr=OcrModels(File(context.filesDir,"ocr-models"))
    private val voices=VoiceModels(File(context.filesDir,"voice-models"))
    private val signal=MutableStateFlow(0L)
    private val downloadsChanged=callbackFlow {
        val prefs=context.getSharedPreferences("file_downloads",Context.MODE_PRIVATE)
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_->trySend(Unit) }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        trySend(Unit)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    private val refreshes=flow {
        // Reconcile external/manual imports and removals even without a preference event.
        while(currentCoroutineContext().isActive){emit(Unit);delay(10000)}
    }
    val state: StateFlow<State> = merge(refreshes,signal.map{Unit},downloadsChanged,
        ModelRegistry.getInstance(context).registeredModels.map{Unit},
        com.sal7one.common_jni.translation.Ct2Catalog.installedLocalModules.map{Unit},
        com.sal7one.common_jni.translation.TranslationCatalog.installedLocalModules.map{Unit},
        com.sal7one.transiber.platform.android.storage.ModelSourceBindings.checks.map{Unit},
        UserPreferences.values(context,"voice-output").map{Unit})
        .conflate().runningFold(State()) { previous,_ ->
            val result=try { State(read()) }
                catch(e:CancellationException){throw e}
                catch(e:Exception){previous.copy(error=e.message ?: e.toString())}
            delay(300)
            result
        }.stateIn(scope,SharingStarted.WhileSubscribed(2000),State())
    fun invalidate(){signal.update { it+1 }}
    fun read(): Snapshot {
        val translationInventory=TranslationModelRegistry.inventory(context)
        val translationRouter=com.sal7one.hearth.core.routing.CapabilityRouter(translationInventory)
        val speechModels=SpeechArtifactCatalog.all
        fun speechSupported(model:com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifact)=
            android.os.Build.SUPPORTED_ABIS.any{abi->abi in model.supportedAbis}
        val registered=ModelRegistry.getInstance(context).registeredModels.value
        val imported=LocalSpeechModels(root).inspect().models
        val speech=speechInstallations.scan(speechModels.filter(::speechSupported),registered,imported)
        val speechBindings=linkedMapOf<String,SpeechBinding>()
        val ready=linkedSetOf<Pair<ModelCapability,String>>()
        val descriptors=mutableListOf<ModelDescriptor>()
        fun register(model:ModelDescriptor,isReady:Boolean){
            descriptors+=model
            if(isReady)ready+=model.capability to model.id
        }
        fun pins(ids:Set<String>)=ids.map{checkNotNull(DownloadAssets.find(it)){"Missing pinned asset: $it"}.pin()}
        for(model in translationInventory.registry.models){
            val installed=translationInventory.ready(model)
            register(model,installed)
            com.sal7one.transiber.platform.android.tasks.translation.AndroidUnderstandingTasks.descriptor(model)?.let{
                register(it,installed && com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
            }
        }
        val qwen=com.sal7one.transiber.platform.android.tasks.translation.AndroidUnderstandingTasks.qwenDescriptor(context)
        val qwenSpec=com.sal7one.common_jni.translation.UnderstandingModelCatalog.qwen
        register(qwen,qwen.runtimeAvailable && runCatching{
            val file=com.sal7one.transiber.platform.android.tasks.translation.AndroidUnderstandingTasks.qwenFile(context)
            file.length()==qwenSpec.bytes && verifier.inspect(file,qwenSpec.sha256).sizeBytes==qwenSpec.bytes
        }.getOrDefault(false))
        for(model in speechModels){
            val ids=model.components?.parts?.map{it.id}?.toSet() ?: setOf(model.id)
            register(ModelDescriptor(model.id,model.label,ModelCapability.SPEECH_RECOGNITION,model.languages,
                model.family,ids,provenance=ModelProvenance(model.publisherUrl,model.license,model.sourceRevision,pins(ids),model.supportedAbis,
                    installation=ModelInstallContract(model.profile?.id ?: model.engine.name.lowercase(),
                        manifestName=if(model.profile!=null)"hearth-speech.json" else null,
                        files=model.components?.parts?.map{ModelFileRequirement(it.fileName,it.bytes,it.sha256)}
                            ?:if(model.kind==com.sal7one.transiber.platform.android.registry.recognition.SpeechArtifactKind.WHISPER)
                                listOf(ModelFileRequirement(model.fileName,model.bytes,model.sha256)) else emptyList())),
                runtimeAvailable=speechSupported(model)),model.id in speech.installedIds)
        }
        for(model in speechModels){
            val installedId=speech.registered[model.id]?.id ?: speech.publisher[model.id]?.id ?: continue
            speechBindings[model.id]=SpeechBinding(model.engine,installedId)
        }
        // Imported packages participate in discovery, selection, and execution under their
        // own stable ID. A package already matched to a pinned catalog identity is not duplicated.
        for(model in imported){
            if(speechBindings.values.any{it.installedId==model.id} || speechModels.any{it.id==model.id})continue
            val languages=model.profile.capabilities.sourceLanguages
            if(languages.isEmpty())continue
            val supported=com.sal7one.transiber.platform.android.resources.recognition.SpeechAbiPolicy.supports(
                model.profile,android.os.Build.SUPPORTED_ABIS.firstOrNull(),android.os.Process.is64Bit())
            val proof=runCatching{verifier.speech(model.root)}.getOrNull()
            val files=proof?.let{
                val entries=org.json.JSONObject(File(model.root,"hearth-speech.json").readText()).getJSONArray("files")
                (0 until entries.length()).map{index->entries.getJSONObject(index).let{
                    ModelFileRequirement(it.getString("path"),it.getLong("bytes"),it.getString("sha256"))
                }}
            }.orEmpty()
            register(ModelDescriptor(model.id,model.profile.label+" · "+model.id.takeLast(6),
                ModelCapability.SPEECH_RECOGNITION,languages,model.profile.backend.name.lowercase(),emptySet(),
                provenance=ModelProvenance(installation=ModelInstallContract(model.profile.id,manifestName="hearth-speech.json",files=files)),
                runtimeAvailable=supported),supported && proof!=null)
            speechBindings[model.id]=SpeechBinding(model.profile.captionEngine,model.id)
        }
        for(model in registered.filter{it.isValid && File(it.path).exists()}){
            if(speechBindings.values.any{it.installedId==model.id} || speechModels.any{it.id==model.id})continue
            val digest=model.digest?.hex ?: continue
            if(runCatching{verifier.inspect(File(model.path),digest)}.isFailure)continue
            val engine=when(model.engineType){
                com.sal7one.transiber.platform.android.registry.ModelEngineType.WHISPER->com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.WHISPER
                com.sal7one.transiber.platform.android.registry.ModelEngineType.VOSK->com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.VOSK
                else->continue
            }
            val languages=if(engine==com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice.WHISPER){
                when(runCatching{File(model.path).inputStream().use{com.sal7one.transiber.platform.android.registry.recognition.whisperVocabulary(it)}}.getOrNull()){
                    51864->setOf("en")
                    51865->com.sal7one.common_jni.language.LanguageCatalog.whisperCodes-"yue"
                    51866->com.sal7one.common_jni.language.LanguageCatalog.whisperCodes
                    else->emptySet()
                }
            }else com.sal7one.transiber.platform.android.registry.recognition.VoskDownloads.findByTreeSha256(model.digest?.hex)?.let{setOf(it.language)}.orEmpty()
            if(languages.isEmpty())continue
            register(ModelDescriptor(model.id,model.name,ModelCapability.SPEECH_RECOGNITION,languages,
                engine.name.lowercase(),emptySet(),
                provenance=ModelProvenance(installation=ModelInstallContract(engine.name.lowercase(),
                    files=if(engine.name=="WHISPER")listOfNotNull(model.digest?.hex?.takeIf{it.matches(Regex("[a-f0-9]{64}"))}?.let{ModelFileRequirement(File(model.path).name,File(model.path).length(),it)})else emptyList(),
                    treeSha256=if(engine.name=="VOSK")digest else null))),true)
            speechBindings[model.id]=SpeechBinding(engine,model.id)
        }
        val verifiedVoiceAssets=VoiceCatalog.assets.filter{asset->
            runCatching{verifier.inspect(voices.file(asset),asset.installedSha256);true}.getOrDefault(false)
        }.map{it.id}.toSet()
        val verifiedOcrAssets=OcrCatalog.assets.filter{asset->
            runCatching{verifier.inspect(ocr.file(asset),asset.sha256);true}.getOrDefault(false)
        }.map{it.id}.toSet()
        for(profile in OcrCatalog.profiles)register(ModelDescriptor(profile.id,profile.label,ModelCapability.TEXT_RECOGNITION,
            profile.languages,profile.engine,profile.assets.map{it.id}.toSet(),
            provenance=ModelProvenance(profile.asset.modelCard,profile.asset.license,profile.asset.revision,pins(profile.assets.map{it.id}.toSet()),
                installation=ModelInstallContract(profile.engine,files=profile.assets.map{ModelFileRequirement(it.installedFilename,it.bytes,it.sha256)})),
                runtimeAvailable=com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context)),profile.assets.all{it.id in verifiedOcrAssets})
        val voiceChoices=linkedMapOf<String,Boolean>()
        for(family in LocalVoiceFamilies.providers.filter{LocalVoiceFamilies.available(context,it.id)}){
            val selected=VoiceSettings.familyVoice(context,family.id).takeIf{it in family.voices} ?: family.voices.firstOrNull() ?: continue
            val all=VoiceCatalog.familyAssets(family.id)
            fun required(voice:String)=if(family.id=="supertonic")VoiceCatalog.core+all.filter{it.filename=="$voice.json"} else all
            fun isReady(voice:String)=family.packageReady(LocalVoiceFamilies.directory(context,family.id),voice,VoiceGender.ANY) &&
                required(voice).all{it.id in verifiedVoiceAssets}
            // Non-Supertonic voices share the same installed package; verify its readiness once.
            val commonReady=if(family.id=="supertonic")false else isReady(selected)
            for(voice in family.voices)voiceChoices[voiceKey(family.id,voice)]=if(family.id=="supertonic")isReady(voice) else commonReady
            val voiceAssets=required(selected)
            val assets=voiceAssets.map{it.id}.toSet()+(if(family.id=="magpie")setOf(DownloadAssets.MAGPIE_TOKENIZER)else emptySet())
            register(ModelDescriptor(family.id,family.label,ModelCapability.SPEECH_OUTPUT,family.languages,family.id,assets,
                provenance=ModelProvenance(all.firstOrNull()?.url,all.map{it.license}.distinct().joinToString(" / ").takeIf{it.isNotBlank()},
                    pins=pins(assets),installation=ModelInstallContract(family.id,
                        files=voiceAssets.map{ModelFileRequirement(it.installedPath,it.installedBytes,it.installedSha256)}))),
                voiceChoices[voiceKey(family.id,selected)]==true)
        }
        for(pack in SyntaxResourceCatalog.packs)register(syntax.descriptor(pack),syntax.ready(pack,verifier))
        val installedLexicons=lexicons.installed()
        val installedLexiconIds=installedLexicons.map{it.id}.toSet()
        for(pack in LanguageResourceCatalog.packs)for(model in pack.descriptors())register(model,pack.id in installedLexiconIds)
        for(lexicon in installedLexicons.filter{LanguageResourceCatalog.find(it.id)==null})for(model in lexicon.descriptors())register(model,true)
        val present=descriptors.filter{(it.capability to it.id) in ready}.flatMap{it.assets}.toSet()+
            verifiedOcrAssets+verifiedVoiceAssets
        val downloads=manager.list()
        val assetStates=descriptors.flatMap{it.assets}.distinct().associateWith{id->
            val row=downloads.filter{it.modelId==id}.minWithOrNull(compareBy<FileDownload>{!it.active}.thenBy{it.id})
            val phase=when {
                id in present -> AssetPhase.PRESENT
                row==null -> AssetPhase.ABSENT
                row.phase=="Verifying" -> AssetPhase.VERIFYING
                row.phase=="Installing" -> AssetPhase.INSTALLING
                row.phase=="Waiting" -> AssetPhase.QUEUED
                row.active -> AssetPhase.TRANSFERRING
                row.paused -> AssetPhase.PAUSED
                row.failed || row.phase=="Interrupted" -> AssetPhase.FAILED
                else -> AssetPhase.ABSENT
            }
            AssetState(id,phase,row?.bytes ?: 0,row?.total ?: DownloadAssets.find(id)?.bytes ?: 0,row?.error?.takeIf{it.isNotBlank()})
        }
        return Snapshot(ResourceInventory(CapabilityRegistry(descriptors),ready,assetStates),
            translationRouter.translationModels(false),translationRouter.translationModels(true),speech,speechBindings,downloads,present,voiceChoices)
    }
    fun voiceReady(snapshot:Snapshot,family:String,voice:String,language:String,gender:VoiceGender=VoiceGender.ANY):Boolean {
        val code=java.util.Locale.forLanguageTag(language).language
        val descriptor=com.sal7one.hearth.core.routing.CapabilityRouter(snapshot.inventory)
            .candidates(ModelCapability.SPEECH_OUTPUT,code).firstOrNull{it.id==family} ?: return false
        if(gender!=VoiceGender.ANY && !LocalVoiceFamilies.verifiedGender(family))return false
        val actual=if(family=="supertonic")com.sal7one.transiber.platform.android.storage.voice.VoiceGenderMapping.supertonicVoice(voice,gender) else voice
        return descriptor.runtimeAvailable && snapshot.voiceReady(family,actual)
    }
    data class ModelKey(val capability:ModelCapability,val id:String)
    private data class Transfer(val id:String,val filename:String,val group:String=id)
    private fun transfers(key:ModelKey,snapshot:Snapshot):List<Transfer>{
        val model=checkNotNull(snapshot.inventory.registry.models.firstOrNull{it.id==key.id && it.capability==key.capability}){"Unknown resource: ${key.id}"}
        check(model.runtimeAvailable){"Model is incompatible with this device: ${model.label}"}
        if(snapshot.inventory.ready(model))return emptyList()
        SyntaxResourceCatalog.find(model.id)?.let{syntax.requireAccepted(it)}
        return when(key.capability){
            ModelCapability.LANGUAGE_UNDERSTANDING -> com.sal7one.common_jni.translation.UnderstandingModelCatalog.find(key.id)?.let{listOf(Transfer(it.id,it.fileName))}
                ?: checkNotNull(TranslationModelRegistry.download(key.id)){"No downloadable asset for ${key.id}"}.transfers.map{Transfer(it.asset.id,it.filename,key.id)}
            ModelCapability.TRANSLATION -> checkNotNull(TranslationModelRegistry.download(key.id)){"No downloadable asset for ${key.id}"}.transfers.map{Transfer(it.asset.id,it.filename,key.id)}
            ModelCapability.SPEECH_RECOGNITION -> {
                val speech=checkNotNull(SpeechArtifactCatalog.find(key.id))
                speech.components?.parts?.map{Transfer(it.id,it.fileName,key.id)} ?: listOf(Transfer(speech.id,speech.fileName))
            }
            else -> model.assets.map { id->Transfer(id,filename(id)) }
        }
    }
    private fun filename(id:String):String =
        OcrCatalog.find(id)?.filename ?: VoiceCatalog.find(id)?.filename ?: SpeechArtifactCatalog.find(id)?.fileName
            ?: if(id==DownloadAssets.MAGPIE_TOKENIZER)"magpie-tokenizer.ranges"
            else checkNotNull(DownloadAssets.find(id)).url.substringAfterLast('/')
    private fun batch(transfers:List<Transfer>,snapshot:Snapshot):ResourceBatch {
        fun groupFor(id:String,fallback:String=id):String =
            SpeechComponents.forPart(id)?.id
                ?: com.sal7one.transiber.platform.android.resources.translation.Ct2Package.part(id)?.spec?.id
                ?: com.sal7one.transiber.platform.android.resources.translation.MarianPackage.part(id)?.pairId
                ?: fallback
        val committed=snapshot.downloads.filter{it.active && it.modelId.isNotBlank() && DownloadAssets.find(it.modelId)!=null}
            .map{Transfer(it.modelId,filename(it.modelId),groupFor(it.modelId))}
        val items=(transfers+committed).map{t->
            val asset=checkNotNull(DownloadAssets.find(t.id)){"Unknown pinned asset: ${t.id}"}
            val group=groupFor(t.id)
            ResourceTransfer(t.id,asset.bytes,asset.installedBytes ?: Math.multiplyExact(asset.bytes,4L),group)
        }
        val progress=snapshot.downloads.groupBy{it.modelId}.mapValues{(_,rows)->rows.maxOf{it.bytes}}
        return ResourceCoordinator.plan(items,snapshot.presentAssets,snapshot.downloads.filter{it.active}.map{it.modelId}.toSet(),progress)
    }
    private fun enqueue(transfers:List<Transfer>,snapshot:Snapshot){
        val plan=batch(transfers,snapshot)
        if(plan.transfers.isEmpty())return
        val byId=transfers.associateBy{it.id}
        try {
            ResourceCoordinator.enqueue(plan,manager.folderUri!=null,DownloadStorage.available(context)){item->
                val transfer=byId.getValue(item.id)
                val asset=checkNotNull(DownloadAssets.find(item.id))
                manager.enqueue(DownloadSpec.parse(asset.url,transfer.filename),true,item.id)
            }
        } finally { invalidate() }
    }
    /** One command owns selection, shared assets, storage preflight and durable queue insertion. */
    @Synchronized fun enqueueModels(keys:List<ModelKey>){
        val snapshot=read()
        enqueue(keys.distinct().flatMap{transfers(it,snapshot)},snapshot)
    }
    fun enqueueTranslation(ids:List<String>)=enqueueModels(ids.map{ModelKey(ModelCapability.TRANSLATION,it)})
    fun enqueueSpeech(id:String)=enqueueModels(listOf(ModelKey(ModelCapability.SPEECH_RECOGNITION,id)))
    fun enqueueAsset(id:String,filename:String)=enqueueAssets(listOf(id to filename))
    @Synchronized fun enqueueAssets(assets:List<Pair<String,String>>){
        enqueue(assets.map{(id,name)->Transfer(id,name)},read())
    }
    companion object{
        private val instances=ConcurrentHashMap<String,ResourceManager>()
        fun get(context:Context):ResourceManager {
            val app=context.applicationContext
            return instances.computeIfAbsent(app.filesDir.absolutePath){ResourceManager(app)}
        }
    }
}
