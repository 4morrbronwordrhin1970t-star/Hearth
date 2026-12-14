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
import com.sal7one.transiber.platform.android.resources.formats.AndroidLanguageResourceFormats
import com.sal7one.transiber.platform.android.resources.formats.ResourceLicenseReview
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
    suspend fun analyzeSyntax(input:com.sal7one.hearth.core.tasks.LanguageContent,ids:List<String>)=syntax.analyze(input,verifier,ids)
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
    private fun physicalAssets(model:ModelDescriptor):Set<String> =
        if(model.capability==ModelCapability.SPEECH_OUTPUT)
            VoiceCatalog.familyAssets(model.id).map{it.id}.toSet()+model.assets
        else model.assets
    fun removalPreview(key:ModelKey,snapshot:Snapshot):ResourceRemovalPlan{
        val model=checkNotNull(snapshot.inventory.registry.find(key.capability,key.id)){"Unknown resource"}
        return snapshot.inventory.removalPlan(model,physicalAssets(model))
    }
    suspend fun removeLanguageResource(key:ModelKey)=removeResource(key)
    suspend fun removeResource(key:ModelKey)=withContext(Dispatchers.IO){
        val lease=com.sal7one.transiber.platform.android.runtime.LocalWorkGate.acquire("Remove installed resource")
        try{
            val snapshot=read()
            val model=checkNotNull(snapshot.inventory.registry.find(key.capability,key.id)){"Unknown resource"}
            val plan=removalPreview(key,snapshot)
            check(plan.allowed){"Resource is shared or required by another installed model"}
            check(snapshot.downloads.none{it.active && it.modelId in physicalAssets(model)}){"Cancel the active download before removing this resource"}
            val binding=AndroidLanguageResourceFormats.find(key.id)
            val registered=ModelRegistry.getInstance(context)
            fun owned(folder:File,file:File)=OwnedResourceFiles.remove(folder.toPath(),file.toPath())
            suspend fun removeRegistered(id:String){
                val row=checkNotNull(registered.getModel(id)){"Registered model no longer exists"}
                val privateRoot=File(context.filesDir,"models")
                if(row.source==ModelRegistry.ModelSource.INTERNAL)owned(privateRoot,File(row.path))
                // External files are references. Forget the registration, never delete the user's original.
                registered.unregisterModel(id,deleteFiles=false)
            }
            if(binding!=null){
                check(plan.preserveAssets.isEmpty()){"This file is used by another installed model"}
                binding.remove(context)
            }else when(key.capability){
                ModelCapability.DICTIONARY,ModelCapability.TEXT_ANALYSIS,ModelCapability.MORPHOLOGY,ModelCapability.SPELLING->{
                    require(model.adapter in setOf("sqlite-lexicon","sqlite-morphology"))
                    lexicons.remove(key.id)
                }
                ModelCapability.TRANSLATION,ModelCapability.LANGUAGE_UNDERSTANDING->{
                    check(plan.preserveAssets.isEmpty()){"This translation package is shared"}
                    val gguf=com.sal7one.common_jni.translation.TranslationCatalog.models.firstOrNull{it.id==key.id}
                    val ct2=com.sal7one.common_jni.translation.Ct2Catalog.find(key.id)
                    val marian=com.sal7one.transiber.platform.android.resources.translation.MarianPackage.pairs.firstOrNull{it.id==key.id}
                    when{
                        gguf!=null->{
                            val folder=File(context.filesDir,"translation-models")
                            val file=com.sal7one.transiber.platform.android.resources.translation.LocalTranslationModels(folder).file(gguf)
                            owned(folder,if(gguf.localModule!=null)file.parentFile!! else file)
                            if(gguf.localModule!=null)com.sal7one.common_jni.translation.TranslationCatalog.restoreLocal(folder)
                        }
                        ct2!=null->{
                            val folder=File(context.filesDir,"ct2-models")
                            owned(folder,com.sal7one.transiber.platform.android.resources.translation.Ct2Package.directory(context,ct2))
                            if(ct2.localModule!=null)com.sal7one.common_jni.translation.Ct2Catalog.restoreLocal(folder)
                        }
                        marian!=null->removeRegistered(checkNotNull(com.sal7one.transiber.platform.android.resources.translation.MarianPackage.installed(context,marian)).id)
                        else->error("No installed translation resource matches this identity")
                    }
                }
                ModelCapability.SPEECH_RECOGNITION->{
                    val speech=checkNotNull(snapshot.speechBindings[key.id]){"Speech model is not installed"}
                    check(snapshot.speechBindings.none{(id,value)->id!=key.id && value.installedId==speech.installedId}){"Speech package is shared by another model"}
                    val privateModel=LocalSpeechModels(root).inspect().models.firstOrNull{it.id==speech.installedId}
                    if(privateModel!=null)owned(root,privateModel.root)else removeRegistered(speech.installedId)
                }
                ModelCapability.TEXT_RECOGNITION->{
                    val folder=File(context.filesDir,"ocr-models")
                    for(id in plan.removeAssets)owned(folder,ocr.file(checkNotNull(OcrCatalog.find(id))))
                }
                ModelCapability.SPEECH_OUTPUT->{
                    val folder=File(context.filesDir,"voice-models")
                    for(id in plan.removeAssets){
                        if(id==DownloadAssets.MAGPIE_TOKENIZER){
                            val tokenizer=File(folder,"magpie/tokenizer")
                            for(part in com.sal7one.hearth.tts.magpie.MagpieCatalog.tokenizer)owned(folder,File(tokenizer,part.filename))
                        }else owned(folder,voices.file(checkNotNull(VoiceCatalog.find(id))))
                    }
                }
                else->error("No removal adapter for this resource")
            }
            manager.markUninstalled(plan.removeAssets)
            Unit
        }finally{lease.close();invalidate()}
    }
    fun openLexicon(language:String,ids:List<String>):com.sal7one.hearth.core.tasks.LexiconReader? =
        lexicons.open(language,ids)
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
            com.sal7one.transiber.platform.android.registry.UnderstandingModelRegistry.descriptor(model)?.let{
                register(it,installed && com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
            }
        }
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
                    revision=pins(assets).mapNotNull{it.revision}.distinct().sorted().joinToString("+").takeIf{it.isNotBlank()},
                    pins=pins(assets),installation=ModelInstallContract(family.id,
                        files=voiceAssets.map{ModelFileRequirement(it.installedPath,it.installedBytes,it.installedSha256)}))),
                voiceChoices[voiceKey(family.id,selected)]==true)
        }
        val installedLexicons=lexicons.installed()
        val installedLexiconIds=installedLexicons.map{it.id}.toSet()
        for(binding in AndroidLanguageResourceFormats.all()){
            val installed=binding.installed(context,verifier,installedLexiconIds)
            for(model in binding.descriptors(context))register(model,installed)
        }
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
            AssetState(id,phase,if(phase==AssetPhase.ABSENT)0 else row?.bytes ?: 0,row?.total ?: DownloadAssets.find(id)?.bytes ?: 0,row?.error?.takeIf{it.isNotBlank()})
        }
        return Snapshot(ResourceInventory(CapabilityRegistry(descriptors,languageResourceCatalogRequirements(),CatalogResourceVersions.relations(descriptors)),ready,assetStates),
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
    private fun languageResourceCatalogRequirements()=com.sal7one.hearth.core.registry.LanguageResourceCatalog.requirements
    data class PreparedModels(val requested:List<ModelKey>,val resolved:List<ModelKey>,val assets:Set<String>,
        val batch:ResourceBatch,val licenses:List<ResourceLicenseReview>,val included:Set<String>)
    private fun transfers(key:ModelKey,snapshot:Snapshot,enforceLicense:Boolean=true):List<Transfer>{
        val model=checkNotNull(snapshot.inventory.registry.models.firstOrNull{it.id==key.id && it.capability==key.capability}){"Unknown resource: ${key.id}"}
        check(model.runtimeAvailable){"Model is incompatible with this device: ${model.label}"}
        if(snapshot.inventory.ready(model))return emptyList()
        AndroidLanguageResourceFormats.find(model.id)?.let{binding->
            if(enforceLicense)binding.requireLicense(context)
            return listOf(Transfer(checkNotNull(binding.asset){"Import the pinned local archive; no download is available"}.id,binding.filename))
        }
        return when(key.capability){
            ModelCapability.LANGUAGE_UNDERSTANDING -> checkNotNull(TranslationModelRegistry.download(key.id)){"No downloadable asset for ${key.id}"}.transfers.map{Transfer(it.asset.id,it.filename,key.id)}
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
    private fun groupFor(id:String,fallback:String=id):String =
            SpeechComponents.forPart(id)?.id
                ?: com.sal7one.transiber.platform.android.resources.translation.Ct2Package.part(id)?.spec?.id
                ?: com.sal7one.transiber.platform.android.resources.translation.MarianPackage.part(id)?.pairId
                ?: fallback
    private fun resourceTransfer(id:String):ResourceTransfer?=DownloadAssets.find(id)?.let{asset->
        ResourceTransfer(id,asset.bytes,asset.installedBytes ?: Math.multiplyExact(asset.bytes,4L),groupFor(id))
    }
    private fun batch(transfers:List<Transfer>,snapshot:Snapshot):ResourceBatch {
        val committed=snapshot.downloads.filter{it.active && it.modelId.isNotBlank() && DownloadAssets.find(it.modelId)!=null}
            .map{Transfer(it.modelId,filename(it.modelId),groupFor(it.modelId))}
        val items=(transfers+committed).map{t->checkNotNull(resourceTransfer(t.id)){"Unknown pinned asset: ${t.id}"}}
        val progress=snapshot.inventory.assets.mapValues{it.value.bytes}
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
        val resolved=ResourceCoordinator.preparationModels(snapshot.inventory,keys.distinct().map{ResourceIdentity(it.capability,it.id)})
        enqueue(resolved.flatMap{transfers(ModelKey(it.capability,it.id),snapshot)},snapshot)
    }
    fun prepareModels(keys:List<ModelKey>,snapshot:Snapshot):PreparedModels{
        val resolved=ResourceCoordinator.preparationModels(snapshot.inventory,keys.distinct().map{ResourceIdentity(it.capability,it.id)})
            .map{ModelKey(it.capability,it.id)}
        val local=resolved.map{it.id}.filter{it in includedIds}.toSet()
        val items=resolved.filterNot{it.id in local}.flatMap{transfers(it,snapshot,false)}
        val assets=items.map{it.id}.filter{it !in snapshot.presentAssets}.toSet()
        val plan=ResourceCoordinator.plan(items.map{checkNotNull(resourceTransfer(it.id))},snapshot.presentAssets,
            snapshot.inventory.assets.values.filter{it.active}.map{it.id}.toSet(),snapshot.inventory.assets.mapValues{it.value.bytes})
        return PreparedModels(keys.distinct(),resolved,assets,plan,resolved.mapNotNull{pendingLanguageLicense(it.id)}.distinctBy{it.id},local)
    }
    private fun checkSpace(ids:Collection<String>,remote:ResourceBatch){
        val local=ids.distinct().sumOf(::bundledBytes)
        val reserve=if(remote.transfers.isEmpty())16L*1024*1024 else 64L*1024*1024
        val required=remote.required(manager.folderUri!=null,reserve)
        check(DownloadStorage.available(context)-local>=required){"Insufficient storage"}
        if(local>0)check(context.filesDir.usableSpace-local>=reserve){"Insufficient storage for included resources"}
    }
    suspend fun enqueuePreparedModels(approved:PreparedModels,accepted:Set<String>)=withContext(Dispatchers.IO){
        fun checked(snapshot:Snapshot):PreparedModels{
            val current=prepareModels(approved.requested,snapshot)
            require(current.resolved.all{it in approved.resolved} && current.assets.all{it in approved.assets} &&
                approved.included.containsAll(current.included)){"Resource plan changed; review it again"}
            require(current.licenses.all{it.id in accepted}){"Review every required resource license"}
            return current
        }
        val current=checked(read())
        checkSpace(current.included,current.batch)
        current.licenses.forEach{acceptLanguageLicense(it.id)}
        for(id in current.included){
            ensureActive()
            installBundledLanguageResource(id)
        }
        ensureActive()
        synchronized(this@ResourceManager){
            val snapshot=read()
            val remaining=checked(snapshot)
            check(remaining.included.isEmpty()){"Included resources still need installation"}
            enqueue(remaining.resolved.flatMap{transfers(it,snapshot)},snapshot)
        }
    }
    fun prepareLanguage(request:LanguagePreparationRequest):LanguagePreparationPlan = prepareLanguage(request,read())
    fun prepareLanguage(request:LanguagePreparationRequest,snapshot:Snapshot):LanguagePreparationPlan =
        ResourceCoordinator.prepareLanguage(snapshot.inventory,request,includedIds,::resourceTransfer)
    fun pendingLanguageLicense(id:String):ResourceLicenseReview?=
        AndroidLanguageResourceFormats.find(id)?.pendingLicense?.invoke(context)
    fun acceptLanguageLicense(id:String){
        val binding=checkNotNull(AndroidLanguageResourceFormats.find(id)){"Unknown language resource"}
        checkNotNull(binding.acceptLicense){"Resource does not require explicit license acceptance"}.invoke(context)
        invalidate()
    }
    fun languageLicenseReviews(plan:LanguagePreparationPlan):List<ResourceLicenseReview> =
        plan.models.mapNotNull{pendingLanguageLicense(it.id)}.distinctBy{it.id}
    fun acceptLanguageLicenses(plan:LanguagePreparationPlan,reviewed:Set<String>){
        val pending=languageLicenseReviews(plan)
        require(pending.all{it.id in reviewed}){"Review every required resource license"}
        require(reviewed.all{id->plan.models.any{it.id==id}}){"License does not belong to this plan"}
        pending.forEach{acceptLanguageLicense(it.id)}
    }
    // APK assets are an optional local input to the same catalog, license and integrity checks.
    private val bundledFiles by lazy { context.assets.list("hearth-language").orEmpty().toSet() }
    private val includedIds by lazy {
        (LanguageResourceCatalog.packs.map{it.id}+SyntaxResourceCatalog.packs.map{it.id})
            .filter{bundledLanguageFile(it)!=null}.toSet()
    }
    fun bundledIds(plan:LanguagePreparationPlan)=plan.models.map{it.id}.distinct().filter{it in includedIds}
    fun bundledBytes(id:String):Long=LanguageResourceCatalog.find(id)?.installedBytes ?: SyntaxResourceCatalog.find(id)?.bytes ?: 0L
    fun bundledLanguageFile(id:String):String?{
        val name=LanguageResourceCatalog.find(id)?.filename ?: SyntaxResourceCatalog.find(id)?.filename ?: return null
        return name.takeIf{it in bundledFiles && '/' !in it && '\\' !in it && it!="." && it!=".."}
    }
    suspend fun installBundledLanguageResource(id:String):String=withContext(Dispatchers.IO){
        val name=checkNotNull(bundledLanguageFile(id)){"Language resource not included"}
        val binding=checkNotNull(AndroidLanguageResourceFormats.find(id))
        binding.requireLicense(context)
        val lease=com.sal7one.transiber.platform.android.runtime.LocalWorkGate.acquire("Install language resource")
        try{
            val job=currentCoroutineContext()
            job.ensureActive()
            val path="hearth-language/$name"
            val pack=LanguageResourceCatalog.find(id)
            val installed=if(pack!=null)lexicons.installPinned(context.assets.open(path),pack){job.ensureActive()}.id
                else SyntaxModelStore(context).installFrom(checkNotNull(SyntaxResourceCatalog.find(id))){context.assets.open(path)}
            check(installed==id)
            installed
        }finally{lease.close();invalidate()}
    }
    suspend fun importPinnedLanguageResource(id:String,uri:android.net.Uri):String=withContext(Dispatchers.IO){
        val binding=checkNotNull(AndroidLanguageResourceFormats.find(id)){"Unknown pinned language resource"}
        val lease=com.sal7one.transiber.platform.android.runtime.LocalWorkGate.acquire("Import language resource")
        try{binding.requireLicense(context);binding.install(context,uri)}
        finally{lease.close();invalidate()}
    }
    suspend fun installLanguage(approved:LanguagePreparationPlan,reviewed:Set<String>)=withContext(Dispatchers.IO){
        val current=prepareLanguage(approved.request,read())
        require(current.models.all{it in approved.models} && current.missingAssets.all{it in approved.missingAssets}){
            "Resources changed. Review your selection."
        }
        val local=bundledIds(current)
        checkSpace(local,current.batch)
        acceptLanguageLicenses(approved,reviewed)
        for(id in local){
            ensureActive()
            installBundledLanguageResource(id)
        }
        ensureActive()
        if(current.batch.transfers.isNotEmpty())enqueueLanguage(current)
    }
    @Synchronized fun enqueueLanguage(approved:LanguagePreparationPlan){
        val snapshot=read()
        val current=prepareLanguage(approved.request,snapshot)
        check(bundledIds(current).isEmpty()){"Included resources still need installation"}
        require(current.models.toSet().all{it in approved.models} && current.missingAssets.all{it in approved.missingAssets}){"Resource plan changed; review it again"}
        enqueue(current.models.flatMap{transfers(ModelKey(it.capability,it.id),snapshot)},snapshot)
    }
    fun prepareModelUpdate(old:ModelKey,replacement:ModelKey,snapshot:Snapshot):PreparedModels{
        val model=checkNotNull(snapshot.inventory.registry.find(old.capability,old.id))
        require(snapshot.inventory.updates(model).any{it.capability==replacement.capability && it.id==replacement.id}){"No declared compatible update"}
        return prepareModels(listOf(replacement),snapshot)
    }
    /** A version update is a normal verified install of the new immutable resource.
     * Old files are deliberately retained for rollback and explicit removal. */
    @Synchronized fun enqueueLanguageUpdate(old:ModelKey,replacement:ModelKey){
        val snapshot=read()
        val model=checkNotNull(snapshot.inventory.registry.find(old.capability,old.id))
        require(snapshot.inventory.updates(model).any{it.capability==replacement.capability && it.id==replacement.id}){"No declared compatible update"}
        val resolved=ResourceCoordinator.preparationModels(snapshot.inventory,listOf(ResourceIdentity(replacement.capability,replacement.id)))
        enqueue(resolved.flatMap{transfers(ModelKey(it.capability,it.id),snapshot)},snapshot)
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
