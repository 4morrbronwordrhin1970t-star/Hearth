package com.sal7one.transiber.ui.workspace.camera

import com.sal7one.transiber.platform.android.tasks.translation.AndroidTranslationTasks

import com.sal7one.transiber.features.ocr.CameraOcrController
import com.sal7one.transiber.features.ocr.OcrSelection
import com.sal7one.transiber.features.ocr.PixelCrop
import com.sal7one.transiber.features.ocr.TranslatedOcrBox
import com.sal7one.transiber.features.ocr.ocrTranslationIssue
import com.sal7one.transiber.features.ocr.ocrTranslationTargets
import com.sal7one.transiber.platform.android.localization.*
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.platform.android.registry.TranslationOptions
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.recognition.*
import com.sal7one.transiber.platform.android.storage.captions.CaptionConfigStore
import com.sal7one.transiber.platform.android.storage.captions.CaptionOverlayConfig
import com.sal7one.transiber.platform.android.storage.translation.ConversationTranslationSettings
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.resources.CompactOcrResources
import com.sal7one.transiber.ui.resources.TranslatorChooser

import com.sal7one.transiber.platform.android.tasks.translation.ConversationTranslatorSnapshot

import com.sal7one.hearth.core.routing.TranslationLanguagePlan
import com.sal7one.transiber.platform.android.resources.TranslationLanguageSetup
import com.sal7one.transiber.ui.resources.PrepareLanguages
import com.sal7one.transiber.ui.resources.rememberLanguageInventory

import com.sal7one.transiber.R as UiR

import com.sal7one.transiber.ui.settings.SettingsOcrLocalUi
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.sal7one.transiber.ui.components.FeatureAction
import com.sal7one.transiber.ui.components.FeatureOptionsSheet
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.sal7one.transiber.platform.android.runtime.ByokPolicy


import com.sal7one.transiber.ui.continuous.screen.ReadingTranslationView
import com.sal7one.hearth.core.vision.PageOcrStage
import kotlinx.coroutines.*
import java.io.File

@OptIn(ExperimentalMaterial3Api::class,ExperimentalLayoutApi::class)
@Composable
internal fun CameraTranslateScreen(onModels: () -> Unit,onConnections: () -> Unit,onDownloads: () -> Unit, onVoices: () -> Unit = {}, sharedImage: android.net.Uri? = null, onShareConsumed: () -> Unit = {}, onReading: () -> Unit, onTranslationModels: () -> Unit = onModels, onUseText: ((String,String,com.sal7one.hearth.core.tasks.ContentOrigin) -> Unit)? = null, inputLanguage: String? = null,inputProfileId:String?=null,inputTarget:String?=null,ownedCapture:CameraCaptureState?=null,onExit:(()->Unit)?=null) {
    val uiText = rememberUiText()

    val context=LocalContext.current;val scope=rememberCoroutineScope();val lifecycle=LocalLifecycleOwner.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val (selection,selectionStore)=rememberOcrPreferences(workspace=inputLanguage!=null)
    val source=selection.source;val target=inputTarget ?: selection.target
    val contextualReady=inputLanguage==null || (inputLanguage==source && (inputTarget==null || inputTarget==selection.target))
    LaunchedEffect(inputLanguage,inputProfileId,inputTarget){
        if(inputLanguage!=null && inputLanguage in OcrSelection.sourceLanguages){
            selectionStore.update{current->
                val next=current.withSource(inputLanguage).let{if(inputTarget==null)it else it.copy(target=inputTarget,translate=true)}
                if(inputProfileId.isNullOrBlank())next else next.withProfile(inputProfileId).also{
                    check(it.source==inputLanguage){"Selected OCR model does not support $inputLanguage"}
                }
            }
        }
    }
    val providerId=selection.providerId;val translate=selection.translate && source!=target
    val translationRevision by ConversationTranslationSettings.revision.collectAsState()
    val models=remember {OcrModels(File(context.filesDir,"ocr-models"))}
    var reader by remember(selection.profileId,selection.legacyMangaPinned) {
        mutableStateOf(models.effectiveProfile(selection.profile,selection.canUseFasterMangaReader).let {it to models.ready(it)})
    }
    val (profile,ready)=reader
    val profileId=profile.id
    val config by remember { CaptionConfigStore.config(context) }.collectAsState(initial=CaptionOverlayConfig())
    val currentConfig by rememberUpdatedState(config)
    val localModelId = selection.translationModel(config.localTranslationModelId)
    var speaking by remember {mutableStateOf(false)}
    var voiceError by remember {mutableStateOf<String?>(null)}
    val voice=remember {com.sal7one.transiber.outputs.speech.VoicePlayer(context){active,error->speaking=active;if(error!=null)voiceError=error}}
    val captureState=ownedCapture ?: remember {CameraCaptureState(context.applicationContext)}
    val controller=captureState.controller;val state by controller.state.collectAsState()
    var previousSettings by remember {mutableStateOf(selection to localModelId)}
    LaunchedEffect(selection,localModelId) {
        val next=selection to localModelId
        if(next!=previousSettings) {
            controller.stop();voice.stop()
            if(next.first.source!=previousSettings.first.source || next.first.profileId!=previousSettings.first.profileId)controller.invalidate()
            else controller.invalidateTranslation()
            previousSettings=next
        }
    }
    var permission by remember {mutableStateOf(ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED)}
    val settingsScroll=rememberScrollState()
    var settings by rememberSaveable {mutableStateOf(false)}
    var editingTranslator by rememberSaveable {mutableStateOf(false)}
    var capture by remember {mutableStateOf<(() -> Unit)?>(null)}
    var selectionImage by remember {mutableStateOf<Bitmap?>(null)}
    var frozen by captureState.frozen
    var captureOrigin by captureState.origin
    var fullImage by captureState.fullImage
    var display by rememberSaveable {mutableStateOf("translation")}
    var selectedLine by remember {mutableStateOf<com.sal7one.common_jni.ocr.OcrLine?>(null)}
    var flash by rememberSaveable {mutableStateOf(false)}
    var flashAvailable by remember {mutableStateOf(false)}
    var torch by remember {mutableStateOf<((Boolean)->Unit)?>(null)}
    var preparation by rememberSaveable {mutableStateOf<String?>(null)}
    var translationFailure by remember {mutableStateOf<String?>(null)}
    var retrying by remember{mutableStateOf(false)}
    val showOriginalPage=display!="translation"
    var selectedBox by remember(frozen,profileId,target) {mutableStateOf<TranslatedOcrBox?>(null)}
    var importing by remember {mutableStateOf(false)}
    val provider=ConversationTranslationSettings.provider(providerId)
    val cloudLanguages=remember(provider,translationRevision) {provider?.let {ConversationTranslationSettings.capabilities(context,it)}}
    val localTranslation=providerId in setOf("","local") && localModelId != TranslationOptions.ML_KIT
    val inventory=rememberLanguageInventory(localModelId,localTranslation && com.sal7one.transiber.platform.android.runtime.LocalModelPolicy.allowed(context))
    val targetCodes=if(localTranslation)inventory.plan.languages else ocrTranslationTargets(selection,localModelId,cloudLanguages,ByokPolicy.FEATURE_BYOK)
    val providerLabel=provider?.label ?: TranslationOptions.label(localModelId)
    fun changeSelection(next: OcrSelection) {
        if(inputLanguage!=null && next.source!=inputLanguage)return
        controller.stop();voice.stop()
        if(next.source!=selection.source || next.profileId!=selection.profileId)controller.invalidate() else controller.invalidateTranslation()
        selectionStore.update { next }
        if(inputLanguage!=null) com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings.model(
            context,"TEXT_RECOGNITION",next.source,id=next.profileId)
    }
    fun selectProfile(id:String){
        val candidate=if(id.isNotBlank())id else com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog.profiles
            .filter{source in it.languages}.let{list->list.firstOrNull{models.ready(it)} ?: list.firstOrNull()}?.id ?: return
        changeSelection(selection.withProfile(candidate))
    }
    val permissionRequest=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){permission=it;if(!it)controller.error(IllegalStateException(uiText(UiR.string.ui_camera_permission_denied_allow_it_in_android_app_settings_or_impo_7f7c7)))}
    // Capture callbacks can outlive the composition that created them. Snapshot the
    // current saved selection at the action boundary, never a captured old profile.
    fun snapshot(selected: OcrSelection): ConversationTranslatorSnapshot? {
        if(!selected.translate || selected.source==selected.target)return null
        check(selected.source in selected.profile.languages) {uiText(UiR.string.ui_choose_a_text_language_supported_by_1_s_4940a, uiText.label(selected.profile))}
        val localId=selected.translationModel(currentConfig.localTranslationModelId)
        val explicit=if(inputLanguage!=null)com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings.current(context).model("TRANSLATION",selected.source,selected.target)else null
        return AndroidTranslationTasks.resolveTask(context,selected.source,selected.target,localId,selected.providerId,explicit)
    }

    fun begin(live: Boolean, bitmap: Bitmap?=null) {scope.launch{
        try {
            val selected=selectionStore.read()
            check(inputLanguage==null || selected.source==inputLanguage){"Choose a compatible recognition model for the selected panel"}
            val activeProfile=withContext(Dispatchers.IO){
                val preferred=models.effectiveProfile(selected.profile,selected.canUseFasterMangaReader)
                val explicit=if(inputLanguage!=null)selected.profileId else preferred.id
                checkNotNull(com.sal7one.transiber.platform.android.tasks.recognition.ImageRecognitionRoutes.resolve(context,selected.source,explicit,preferred.id)){
                    "Prepare image recognition for ${selected.source}"
                }
            }
            reader=activeProfile to true
            if(bitmap != null)frozen=bitmap
            val route=try{withContext(Dispatchers.IO){snapshot(selected)}}catch(e:CancellationException){throw e}catch(e:Exception){
                translationFailure=e.message ?: e.toString();null
            }
            if(selectionStore.read()!=selected)return@launch
            controller.start(activeProfile,selected.source,selected.target,route,live,bitmap?.copy(Bitmap.Config.ARGB_8888,false),
                positioned=!live,origin=if(live)com.sal7one.hearth.core.tasks.ContentOrigin.CAMERA else captureOrigin)
        } catch(e: CancellationException){throw e}
        catch(e: Exception){controller.error(e);if(!ready)preparation="ocr"}
    }}
    fun retryTranslation(){
        if(state.text.isBlank() || retrying)return
        retrying=true;translationFailure=null
        scope.launch{
            try{
                val selected=selectionStore.read()
                val route=withContext(Dispatchers.IO){snapshot(selected)}
                if(route!=null)controller.translateExisting(route,selected.source,selected.target,captureOrigin)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){translationFailure=e.message ?: e.toString();preparation="translation"}
            finally{retrying=false}
        }
    }
    fun recognizePhoto(bitmap: Bitmap) {
        controller.stop();controller.invalidate();frozen=bitmap;display="translation"
        scope.launch{controller.awaitStopped();begin(false,bitmap)}
    }
    fun photo(bitmap: Bitmap) {
        fullImage=bitmap
        if(selectionStore.read().profile.engine == "manga") {controller.stop();controller.invalidate();frozen=bitmap;selectionImage=bitmap}
        else if(!ready){controller.stop();controller.invalidate();frozen=bitmap;preparation="ocr"}
        else recognizePhoto(bitmap)
    }
    fun importPhoto(uri: android.net.Uri,consumed:()->Unit={}) { scope.launch {
        importing=true
        try {
            val bitmap=withContext(Dispatchers.IO){ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver,uri)){decoder,info,_ ->
                check(info.size.width>0 && info.size.height>0 && info.size.width.toLong()*info.size.height<=100_000_000) {uiText(UiR.string.ui_photo_dimensions_exceed_the_100_megapixel_import_limit_d37e7)}
                val scale=minOf(1f,1600f/maxOf(info.size.width,info.size.height));decoder.setTargetSize(maxOf(1,(info.size.width*scale).toInt()),maxOf(1,(info.size.height*scale).toInt()));decoder.allocator=ImageDecoder.ALLOCATOR_SOFTWARE
            }}
            captureOrigin=com.sal7one.hearth.core.tasks.ContentOrigin.IMAGE
            photo(bitmap);consumed()
        }catch(e: CancellationException){throw e}catch(e: Exception){controller.error(e)}finally{importing=false}
    }}
    val savePhoto=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")){uri->
        if(uri!=null)scope.launch{
            try{
                val image=requireNotNull(frozen)
                withContext(Dispatchers.IO){context.contentResolver.openOutputStream(uri)?.use{check(image.compress(Bitmap.CompressFormat.PNG,100,it)){"Unable to write image"}} ?: error("Cannot open destination")}
            }catch(e:CancellationException){throw e}catch(e:Exception){controller.error(e)}
        }
    }
    val imagePicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri -> if(uri!=null)importPhoto(uri)}
    LaunchedEffect(sharedImage,contextualReady) {if(contextualReady)sharedImage?.let {uri->
        if(!importing)importPhoto(uri,onShareConsumed)
    }}
    LaunchedEffect(selection.profileId,selection.legacyMangaPinned,state.running,state.closing) {
        while(isActive && !state.running && !state.closing) {
            reader=withContext(Dispatchers.IO) {models.effectiveProfile(selection.profile,selection.canUseFasterMangaReader).let {it to models.ready(it)}}
            delay(1200)
        }
    }
    var historyKey by rememberSaveable{mutableStateOf("")}
    var historyId by rememberSaveable{mutableStateOf(java.util.UUID.randomUUID().toString())}
    LaunchedEffect(frozen,state.text,state.translation,state.processing,state.translating,state.error){
        if(frozen==null || state.processing || state.translating || state.loading || state.text.isBlank())return@LaunchedEffect
        if(!com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings.current(context).saveHistory)return@LaunchedEffect
        val key=state.text+"\u0000"+state.translation+source+target
        if(key==historyKey)return@LaunchedEffect
        if(historyKey.isNotBlank() && historyKey.substringBefore('\u0000')!=state.text)historyId=java.util.UUID.randomUUID().toString()
        val entry=com.sal7one.transiber.platform.android.storage.history.WorkspaceRecord(id=historyId,kind="image",original=state.text,translation=state.translation,source=source,target=target)
        try{withContext(Dispatchers.IO){com.sal7one.transiber.platform.android.storage.history.WorkspaceRecordStore.get(context).record(entry)};historyKey=key}
        catch(e:CancellationException){throw e}catch(e:Exception){controller.error(e)}
    }
    DisposableEffect(lifecycle) {
        val observer=LifecycleEventObserver {_,event -> if(event==Lifecycle.Event.ON_STOP){controller.stop();voice.stop()};if(event==Lifecycle.Event.ON_RESUME)permission=ContextCompat.checkSelfPermission(context,Manifest.permission.CAMERA)==PackageManager.PERMISSION_GRANTED}
        lifecycle.lifecycle.addObserver(observer)
        onDispose {lifecycle.lifecycle.removeObserver(observer);controller.stop();if(ownedCapture==null)captureState.close();voice.close()}
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            Text(uiText.languageName(source)+(if(translate)" → "+uiText.languageName(target) else ""),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            IconButton(onClick={settings=true}){Icon(Icons.Default.Tune,t("辨識設定","Recognition settings"))}
        }
        if(frozen!=null)FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf("translation" to t("譯文","Translation"),"original" to t("原圖","Original"),"boxes" to t("辨識框","Text boxes")).filter{translate || it.first!="translation"}.forEach{(key,label)->
                FilterChip(display==key,{display=key},label={Text(label)})
            }
        }
        if(frozen!=null && !state.running && state.text.isBlank())Text(uiText(UiR.string.ui_settings_changed_tap_translate_again_to_update_this_photo_f837e),style=MaterialTheme.typography.bodySmall)
        if(translate && provider != null)Text(uiText(UiR.string.ui_only_recognized_text_is_sent_to_1_s_camera_images_stay_on_your_ph_0beab, provider.label),style=MaterialTheme.typography.bodySmall)
        Box(Modifier.fillMaxWidth().heightIn(min=280.dp,max=480.dp).aspectRatio(frozen?.let{it.width.toFloat()/it.height.coerceAtLeast(1)}?.coerceIn(.7f,1.8f) ?: .85f).background(Color.Black),contentAlignment=Alignment.Center) {
            if(permission && frozen==null && !importing && sharedImage==null)CameraPreview(Modifier.fillMaxSize(),state.live && !state.loading,
                onFrame={controller.offer(it)},onCaptureReady={capture=it},onPhoto={captureOrigin=com.sal7one.hearth.core.tasks.ContentOrigin.CAMERA;photo(it)},onError=controller::error,
                onTorchReady={hasFlash,action->flashAvailable=hasFlash;torch=action})
            else if(!permission && frozen==null && sharedImage==null)Column(horizontalAlignment=Alignment.CenterHorizontally){
                Button(onClick={permissionRequest.launch(Manifest.permission.CAMERA)}){Text(uiText(UiR.string.ui_open_camera_672b0))}
                if(state.error!=null)TextButton(onClick={context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:"+context.packageName)))}){Text(t("系統權限設定","App permissions"))}
            }
            var zoom by remember(frozen){mutableFloatStateOf(1f)}
            var pan by remember(frozen){mutableStateOf(Offset.Zero)}
            val transform=rememberTransformableState{scale,offset,_->
                zoom=(zoom*scale).coerceIn(1f,4f);pan=if(zoom==1f)Offset.Zero else pan+offset
            }
            Box(Modifier.fillMaxSize().clipToBounds()){
            Box(Modifier.fillMaxSize().then(if(frozen==null)Modifier else Modifier.transformable(transform).graphicsLayer{
                scaleX=zoom;scaleY=zoom;translationX=pan.x.coerceIn(-size.width*(zoom-1)/2,size.width*(zoom-1)/2);translationY=pan.y.coerceIn(-size.height*(zoom-1)/2,size.height*(zoom-1)/2)
            })){
            frozen?.let {Image(it.asImageBitmap(),uiText(UiR.string.ui_captured_image_7fc88),Modifier.fillMaxSize().background(Color.Black),contentScale=ContentScale.Fit)}
            if(frozen!=null && display=="translation" && state.boxTranslations.isNotEmpty())AndroidView(
                factory={ReadingTranslationView(it){box -> selectedBox=box}},modifier=Modifier.fillMaxSize(),
                update={view ->
                    val area=PixelCrop(0,0,state.width,state.height)
                    view.showOriginal=showOriginalPage
                    view.updateRegions(state.regions,state.width,state.height,area)
                    view.update(state.boxTranslations,state.width,state.height,area)
                })
            else if((state.regions.isNotEmpty() || state.lines.isNotEmpty()) && (frozen!=null && display=="boxes" || state.live))Canvas(Modifier.fillMaxSize().clearAndSetSemantics {}.pointerInput(state.lines,state.width,state.height){
                detectTapGestures{p->
                    val scale=minOf(size.width.toFloat()/state.width,size.height.toFloat()/state.height)
                    if(scale>0){
                        val x=(p.x-(size.width-state.width*scale)/2)/scale
                        val y=(p.y-(size.height-state.height*scale)/2)/scale
                        selectedLine=state.lines.firstOrNull{x>=it.x && x<=it.x+it.width && y>=it.y && y<=it.y+it.height}
                    }
                }
            }) {
                val scale=minOf(size.width/state.width,size.height/state.height)
                val dx=(size.width-state.width*scale)/2;val dy=(size.height-state.height*scale)/2
                val bounds=if(state.regions.isNotEmpty())state.regions.map {it.bounds} else state.lines.map {com.sal7one.hearth.core.vision.OcrRect(it.x,it.y,it.width,it.height)}
                bounds.forEach {rect ->
                    val origin=Offset(dx+rect.x*scale,dy+rect.y*scale);val area=Size(rect.width*scale,rect.height*scale)
                    drawRect(Color(0x1A2DD4BF),origin,area)
                    drawRect(Color(0xFF2DD4BF),origin,area,style=Stroke(2.dp.toPx()))
                }
            }
            }}
        }
        if(!ready) {
            Text(t("尚未準備圖片辨識資源","Image recognition resources are not ready"),style=MaterialTheme.typography.bodySmall)
            TextButton(onClick={preparation="ocr"}){Text(t("準備資源","Prepare resources"))}
        }
        FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {

            if(frozen==null)Button(onClick={capture?.invoke()},modifier=Modifier.heightIn(min=56.dp),enabled=permission&&capture!=null&&!state.loading&&!state.closing&&!importing){Text(if(translate) uiText(UiR.string.ui_capture_translate_a1034) else uiText(UiR.string.ui_capture_read_bc5ec))}
            if(frozen==null)OutlinedButton(onClick={imagePicker.launch(arrayOf("image/*"))},modifier=Modifier.heightIn(min=56.dp),enabled=!state.loading&&!state.closing&&!importing){Text(if(importing)uiText(UiR.string.ui_opening_b1b85) else uiText(UiR.string.ui_choose_photo_4a7ed))}
            if(frozen==null && flashAvailable)IconButton(onClick={flash=!flash;torch?.invoke(flash)}){Icon(if(flash)Icons.Default.FlashOn else Icons.Default.FlashOff,t("補光燈","Flashlight"))}
            if(frozen==null && profile.live)TextButton(onClick={if(ready)begin(true)else preparation="ocr"},enabled=permission&&!state.running&&!importing&&capture!=null){Text(uiText(UiR.string.ui_start_live_3d3ad))}

            if(state.running)OutlinedButton(onClick={controller.stop()},enabled=!state.closing){Text(if(state.closing)uiText(UiR.string.ui_stopping_827c9) else uiText(UiR.string.ui_stop_9e253))}
            if(frozen!=null)OutlinedButton(onClick={controller.stop();selectionImage=fullImage ?: frozen},enabled=!state.loading&&!state.closing){Text(uiText(UiR.string.ui_draw_text_area_22b57))}
            if(fullImage!=null && frozen!==fullImage)TextButton(onClick={controller.stop();scope.launch{controller.awaitStopped();fullImage?.let{begin(false,it)}}}){Text(t("整張圖片","Whole image"))}
            if(frozen!=null)OutlinedButton(onClick={val image=frozen;controller.stop();scope.launch{controller.awaitStopped();if(ready)image?.let{begin(false,it)}else preparation="ocr"}},enabled=!state.loading&&!state.closing){Text(t("重新辨識","Recognize again"))}
            if(frozen!=null)TextButton(onClick={controller.stop();controller.invalidate();frozen=null;fullImage=null;translationFailure=null}){Text(uiText(UiR.string.ui_retake_16457))}
            if(frozen!=null)TextButton(onClick={imagePicker.launch(arrayOf("image/*"))},enabled=!importing&&!state.closing){Text(t("更換圖片","Choose another image"))}
            if(frozen!=null)TextButton(onClick={savePhoto.launch("Hearth-image.png")}){Text(t("儲存原圖","Save image"))}
        }
        if(onUseText != null && state.text.isNotBlank() && !state.processing && !state.loading)
            Button(onClick={val value=state.text;controller.stop();scope.launch{controller.awaitStopped();onUseText(value,source,captureOrigin)}},modifier=Modifier.fillMaxWidth()){Text(if(context.resources.configuration.locales[0].language=="zh") "使用辨識文字" else "Use recognized text")}

        if(state.loading || state.processing || state.translating || state.closing)LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(when{state.closing->uiText(UiR.string.ui_releasing_models_53a44);state.loading->uiText(UiR.string.ui_loading_1_s_aba14, uiText.label(profile));state.processing && state.stage==PageOcrStage.SEGMENTATION->uiText(UiR.string.ocr_koharu_refining);state.processing && state.stage==PageOcrStage.CLEANUP->uiText(UiR.string.ocr_cleaning_background);state.detecting->uiText(UiR.string.ocr_detecting_regions);state.processing && state.regions.isNotEmpty()->uiText(UiR.string.ocr_reading_regions,state.lines.size,state.regions.size);state.translating->uiText(UiR.string.ui_translating_settled_text_06e2b);state.live->uiText(UiR.string.ui_live_ocr_1_s_ms_hold_steady_c9ca4, state.ocrMs);state.running->uiText(UiR.string.ui_captured_ocr_1_s_ms_faf13, state.ocrMs);else->uiText(UiR.string.ui_ready_camera_opens_only_on_this_page_ae38b)},style=MaterialTheme.typography.bodySmall)
        (voiceError ?: state.error ?: translationFailure)?.let {Text(it,color=MaterialTheme.colorScheme.error,modifier=Modifier.semantics {liveRegion=LiveRegionMode.Polite})}
        if(translate && state.text.isNotBlank() && (state.translation.isBlank() || state.error!=null || translationFailure!=null) && !state.translating && !state.processing)
            OutlinedButton(onClick=::retryTranslation,enabled=!retrying&&!state.closing){Text(t("僅重試翻譯","Retry translation only"))}
        if(state.running && !state.loading && state.text.isBlank())Text(uiText(UiR.string.ui_no_readable_text_yet_hold_the_phone_level_move_closer_or_capture_8a5e9))
        if(speaking)OutlinedButton(onClick=voice::stop){Text(uiText(UiR.string.ui_stop_speech_3f0d2))}
        if(state.text.isNotBlank()) {
            Text(uiText(UiR.string.ui_original_c0a80),style=MaterialTheme.typography.titleSmall)
            SelectionContainer{Text(state.text)}
            if(display=="boxes" && frozen!=null)state.lines.forEachIndexed{i,line->
                TextButton(onClick={selectedLine=line}){Text("${i+1}. ${line.text.take(100)}")}
            }
            if(state.translation.isNotBlank()){Text(uiText(UiR.string.ui_translation_ac26a),style=MaterialTheme.typography.titleSmall);SelectionContainer{Text(state.translation,style=MaterialTheme.typography.titleLarge)}}
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                com.sal7one.transiber.ui.components.ReadAloudButtons(uiText(UiR.string.ui_original_c0a80),onPlay={system->voiceError=null;voice.speak(state.text,source,if(system)com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.CUSTOM)},onSetup=onVoices)
                if(state.translation.isNotBlank())com.sal7one.transiber.ui.components.ReadAloudButtons(uiText(UiR.string.ui_translation_ac26a),onPlay={system->voiceError=null;voice.speak(state.translation,target,if(system)com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.CUSTOM)},onSetup=onVoices)
                TextButton(onClick={(context.getSystemService(ClipboardManager::class.java)).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_original_text_48909),state.text))}){Text(uiText(UiR.string.ui_copy_original_ae008))}
                if(state.translation.isNotBlank())TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_translation_ac26a),state.translation))}){Text(uiText(UiR.string.ui_copy_translation_ef0c0))}
            }
        }
        if(sharedImage!=null && frozen==null && !importing)TextButton(onClick={importPhoto(sharedImage,onShareConsumed)}){Text(t("重試開啟圖片","Retry opening image"))}
        if(state.text.isNotBlank())TextButton(onClick={
            val result=if(state.translation.isNotBlank())state.text+"\n\n"+state.translation else state.text
            context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT,result),null))
        }){Text(t("分享文字結果","Share text result"))}
    }
    selectedBox?.let {box -> AlertDialog(onDismissRequest={selectedBox=null},
        title={Text(uiText(UiR.string.ui_translation_ac26a))},
        text={Column(Modifier.heightIn(max=360.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            SelectionContainer {Text(box.line.text)}
            SelectionContainer {Text(box.translation,style=MaterialTheme.typography.titleLarge)}
            com.sal7one.transiber.ui.components.ReadAloudButtons(uiText(UiR.string.ui_translation_ac26a),
                onPlay={system -> voiceError=null;voice.speak(box.translation,target,if(system)com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.SYSTEM else com.sal7one.transiber.platform.android.registry.speech.VoicePlaybackMode.CUSTOM)},onSetup=onVoices)
        }},confirmButton={TextButton(onClick={selectedBox=null}){Text(uiText(UiR.string.ui_done_e9b45))}},
        dismissButton={TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(uiText(UiR.string.ui_translation_ac26a),box.translation))}){Text(uiText(UiR.string.ui_copy_translation_ef0c0))}})
    }
    selectedLine?.let{line->AlertDialog(onDismissRequest={selectedLine=null},title={Text(t("辨識文字","Recognized text"))},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){SelectionContainer{Text(line.text)};state.boxTranslations.firstOrNull{it.line==line}?.let{SelectionContainer{Text(it.translation)}}}},
        confirmButton={TextButton(onClick={selectedLine=null}){Text(t("完成","Done"))}},
        dismissButton={TextButton(onClick={context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Hearth",line.text))}){Text(t("複製","Copy"))}})}
    preparation?.let{kind->FeatureOptionsSheet(t("準備資源","Prepare resources"),{preparation=null}){
        if(kind=="ocr"){
            CompactOcrResources(source,profileId,onSelect=::selectProfile)
            Button(enabled=ready,onClick={preparation=null;val image=frozen;if(image!=null){controller.stop();scope.launch{controller.awaitStopped();begin(false,image)}}},modifier=Modifier.fillMaxWidth()){Text(t("繼續辨識","Continue recognition"))}
            TextButton(onClick=onDownloads){Text(t("下載管理","Downloads"))}
        }else{
            if(localTranslation)PrepareLanguages(inventory,listOf(source to target),onDownloads)
            TextButton(onClick={preparation=null;editingTranslator=true;settings=true}){Text(t("其他翻譯方式","Other translation methods"))}
            Button(onClick={preparation=null;retryTranslation()},modifier=Modifier.fillMaxWidth()){Text(t("繼續翻譯","Continue translation"))}
        }
    }}
    selectionImage?.let { image -> DrawOcrRegion(image,onDismiss={selectionImage=null},onConfirm={crop->
        selectionImage=null
        scope.launch {controller.stop();controller.awaitStopped();begin(false,crop)}
    }) }
    if(settings)FeatureOptionsSheet(uiText(UiR.string.ui_camera_reading_settings_a67f8), {settings=false}, settingsScroll) {
            OcrLanguageControls(selection,targetCodes,providerLabel,::changeSelection,{editingTranslator=false},enabled=!state.closing,
                onTranslator={editingTranslator=true},translationIssue=if(localTranslation)null else uiText.ocrTranslationIssue(selection,localModelId,cloudLanguages,ByokPolicy.FEATURE_BYOK),reader=profile,recognitionOnly=inputLanguage!=null)
            OutlinedButton(onClick={voice.stop();onVoices()}){Text(uiText(UiR.string.ui_voices_read_aloud_64e95))}
            TranslatorChooser(providerId,localModelId,uiText(UiR.string.ui_used_by_camera_and_the_screen_reading_overlay_ef332),source,target,
                enabled=!state.closing,initiallyExpanded=editingTranslator,onModels=onTranslationModels, onSelect={provider,model->scope.launch {
                    try { controller.stop();controller.invalidateTranslation();voice.stop();selectionStore.update {it.withTranslator(provider,model)} }
                    catch(e: kotlinx.coroutines.CancellationException){throw e}
                catch(e: Exception){controller.error(e)}
                }})
            Text(uiText(UiR.string.ui_changing_settings_stops_recognition_your_captured_photo_stays_ava_a5b31),style=MaterialTheme.typography.bodySmall)
            HorizontalDivider()
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)){CompactOcrResources(source,profileId,onSelect=::selectProfile)}
    }
}
