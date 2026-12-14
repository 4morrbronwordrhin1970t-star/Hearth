package com.sal7one.transiber.ui.workspace

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.sal7one.hearth.core.workspace.WorkspacePassage
import com.sal7one.hearth.core.workspace.WorkspaceSelection
import androidx.compose.ui.unit.dp
import com.sal7one.common_jni.language.LanguageCatalog
import com.sal7one.transiber.R
import com.sal7one.transiber.platform.android.localization.languageName
import com.sal7one.transiber.ui.i18n.rememberUiText
import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.theme.glassPanel

/** A physical panel renders input or result without owning engines, storage or tasks. */
@OptIn(ExperimentalLayoutApi::class,ExperimentalFoundationApi::class)
@Composable
internal fun TranslationWorkspacePanel(side:Int,language:String,value:String,enabled:Boolean,rotated:Boolean,
    translating:Boolean,recording:Boolean,microphoneEnabled:Boolean,partial:String,speaking:Boolean,
    onLanguage:()->Unit,onRotate:()->Unit,onEdit:(String)->Unit,onMic:()->Unit,
    onCamera:()->Unit,onImage:()->Unit,onFile:()->Unit,onVoice:()->Unit,onVoiceSettings:()->Unit,onCopy:()->Unit,onClear:()->Unit,
    activeRange:WorkspacePassage?=null,onAnalyzeSelection:((WorkspacePassage)->Unit)?=null) {
    val uiText=rememberUiText()
    val chinese=LocalContext.current.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    var menu by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val displayed=if(recording && partial.isNotBlank())partial else value
    var editor by remember(side,language){mutableStateOf(TextFieldValue(displayed,TextRange(displayed.length)))}
    val field=if(editor.text==displayed)editor else TextFieldValue(displayed,TextRange(displayed.length))
    SideEffect{if(editor!=field)editor=field}
    var applied by remember(side,language){mutableStateOf<WorkspacePassage?>(null)}
    LaunchedEffect(activeRange,displayed,recording){
        if(!recording && editor.text==displayed){
            val previous=applied
            if(activeRange!=null && WorkspaceSelection.range(displayed,activeRange.start,activeRange.end)==activeRange){
                editor=editor.copy(selection=TextRange(activeRange.start,activeRange.end),composition=null)
            }else if(previous!=null && editor.selection.min==previous.start && editor.selection.max==previous.end){
                editor=editor.copy(selection=TextRange(editor.selection.max))
            }
            applied=activeRange
        }
    }
    val selection=if(displayed==value && !recording && !translating)
        WorkspaceSelection.range(value,field.selection.start,field.selection.end) else null
    Column(Modifier.fillMaxWidth().then(if(rotated)Modifier.rotate(180f) else Modifier)
        .glassPanel().padding(AppDesign.Dimens.SpacingSm),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            TextButton(onClick=onLanguage,enabled=enabled,modifier=Modifier.weight(1f).testTag(if(side==0)"source-language" else "target-language"),contentPadding=PaddingValues(horizontal=AppDesign.Dimens.SpacingXs)){
                Text(LanguageCatalog.option(language).flag,Modifier.padding(end=AppDesign.Dimens.SpacingSm))
                Text(uiText.languageName(language),Modifier.weight(1f),style=MaterialTheme.typography.titleMedium,maxLines=1,overflow=TextOverflow.Ellipsis)
                Icon(Icons.Default.ExpandMore,null)
            }
            if(side==0)IconButton(onClick=onRotate,modifier=Modifier.testTag("flip-translation")){Icon(Icons.Default.ScreenRotation,t("翻轉畫面","Rotate panel"))}
            
            IconButton(enabled=enabled && value.isNotBlank(),onClick=onClear){Icon(Icons.Default.Clear,uiText(R.string.ui_clear_text_19135))}
        }
        TextField(field,{next->
            editor=next
            if(next.text!=displayed)onEdit(next.text)
        },enabled=enabled,
            placeholder={Text(if(translating)uiText(R.string.ui_translating_ae47b) else uiText(R.string.ui_enter_text_9c05f),color=MaterialTheme.colorScheme.onSurfaceVariant)},
            minLines=4,maxLines=4,shape=RoundedCornerShape(24.dp),modifier=Modifier.fillMaxWidth().testTag("translation-panel-$side"),
            textStyle=MaterialTheme.typography.titleMedium,
            colors=TextFieldDefaults.colors(focusedContainerColor=Color.Transparent,unfocusedContainerColor=Color.Transparent,disabledContainerColor=Color.Transparent,
                focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent,disabledIndicatorColor=Color.Transparent))
        if(onAnalyzeSelection!=null && selection!=null && selection!=activeRange){
            Row(verticalAlignment=Alignment.CenterVertically){
                TextButton(enabled=enabled,onClick={onAnalyzeSelection(selection)},modifier=Modifier.testTag("analyze-selection-$side")){
                    Text(t("分析選取文字","Analyze selection"))
                }
                Text(selection.text(value).take(40),style=MaterialTheme.typography.labelSmall,maxLines=1,overflow=TextOverflow.Ellipsis)
            }
        }
        FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingXs)){
            FilledTonalIconButton(onClick=onMic,enabled=microphoneEnabled,modifier=Modifier.testTag(if(side==0)"voice-translate" else "voice-reply")){
                Icon(if(recording)Icons.Default.Stop else Icons.Default.Mic,t("語音輸入","Voice input"))
            }
            IconButton(onClick={menu=true},enabled=enabled){Icon(Icons.Default.AttachFile,t("匯入","Import"))}
            if(menu)com.sal7one.transiber.ui.components.FeatureOptionsSheet(
                t("匯入至","Import into ") + uiText.languageName(language),{menu=false}){
                com.sal7one.transiber.ui.components.FeatureAction(t("拍攝照片","Take a photo"),Icons.Default.CameraAlt,{menu=false;onCamera()})
                com.sal7one.transiber.ui.components.FeatureAction(t("選擇圖片","Choose image"),Icons.Default.Image,{menu=false;onImage()})
                com.sal7one.transiber.ui.components.FeatureAction(t("選擇檔案","Choose file"),Icons.AutoMirrored.Filled.InsertDriveFile,{menu=false;onFile()})
            }
            Box(Modifier.size(48.dp).combinedClickable(enabled=enabled,role=Role.Button,
                onClick={if(value.isNotBlank() || speaking)onVoice() else onVoiceSettings()},
                onLongClickLabel=t("朗讀設定","Read-aloud settings"),onLongClick=onVoiceSettings),contentAlignment=Alignment.Center){
                Icon(if(speaking)Icons.Default.Stop else Icons.Default.VolumeUp,t("朗讀","Read aloud"),
                    tint=if(value.isNotBlank() || speaking)MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton(enabled=value.isNotBlank(),onClick=onCopy){Icon(Icons.Default.ContentCopy,uiText(R.string.ui_copy_af74f))}
        }
    }
}
