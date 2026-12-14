package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import com.sal7one.hearth.core.workspace.WorkspacePassage
import com.sal7one.hearth.core.workspace.WorkspaceSelection
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.icons.HearthIcons
import com.sal7one.hearth.desktop.ui.language.LanguageOption
import com.sal7one.hearth.desktop.ui.language.LanguagePicker
import com.sal7one.hearth.desktop.ui.theme.*

@Composable
internal fun TranslationWorkspacePanel(side:Int,language:String,languages:List<LanguageOption>,value:String,
    editable:Boolean,enabled:Boolean,recording:Boolean,speaking:Boolean,actions:TranslateActions,onEdit:(String)->Unit,
    modifier:Modifier=Modifier,rotated:Boolean=false,onAnalyzeSelection:((WorkspacePassage)->Unit)?=null) {
    val colors=HearthTheme.colors
    var editor by remember(side,language){mutableStateOf(TextFieldValue(value,TextRange(value.length)))}
    val field=if(editor.text==value)editor else TextFieldValue(value,TextRange(value.length))
    SideEffect{if(editor!=field)editor=field}
    val selection=if(!recording)WorkspaceSelection.range(value,field.selection.start,field.selection.end) else null
    HearthCard(modifier.then(if(rotated)Modifier.rotate(180f)else Modifier),padding=18.dp) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
            LanguagePicker("Language",language,languages,
                if(side==0)actions.onSourceLanguage else actions.onTargetLanguage,enabled=editable,onLanguageDetails={actions.onLanguageResources(side,it)})
            Spacer(Modifier.weight(1f))
            if(side==0)HearthButton("Flip",actions.onFlip,tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=editable)
            Text("${value.length} / ${TranslateCopy.MAX_CHARS}",style=HearthType.small,color=colors.muted)
            HearthButton("",{onEdit("")},tone=ButtonTone.Ghost,size=ButtonSize.Small,icon=HearthIcons.Close,enabled=editable&&value.isNotBlank())
        }
        Spacer(Modifier.height(12.dp))
        BasicTextField(value=field,onValueChange={next->
            if(next.text.length<=TranslateCopy.MAX_CHARS){
                editor=next
                if(next.text!=value)onEdit(next.text)
            }
        },enabled=editable,
            textStyle=HearthType.body.copy(color=colors.text,fontSize=15.sp),cursorBrush=SolidColor(colors.accent),
            modifier=Modifier.fillMaxWidth().heightIn(min=260.dp,max=460.dp)
                .background(colors.surface2,RoundedCornerShape(12.dp)).border(1.dp,colors.border,RoundedCornerShape(12.dp)).padding(14.dp),
            decorationBox={inner->Box{if(value.isEmpty())Text(TranslateCopy.PLACEHOLDER,style=HearthType.small,color=colors.faint);inner()}})
        if(onAnalyzeSelection!=null && value.isNotBlank())Row(verticalAlignment=Alignment.CenterVertically){
            HearthButton("Analyze selection",{selection?.let(onAnalyzeSelection)},enabled=editable && enabled && selection!=null,size=ButtonSize.Small,tone=ButtonTone.Ghost)
            Text(selection?.text(value)?.take(40)?:"Select a word or sentence",style=HearthType.small,color=colors.muted)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically){
            HearthButton(if(recording)"Finish" else "Speak",{if(recording)actions.onStop() else actions.onSpeak(side)},
                tone=ButtonTone.Ghost,size=ButtonSize.Small,icon=if(recording)HearthIcons.Stop else HearthIcons.Microphone,enabled=enabled||recording)
            var importing by remember{mutableStateOf(false)}
            Box{
                HearthButton("Import",{importing=true},tone=ButtonTone.Ghost,size=ButtonSize.Small,icon=HearthIcons.Folder,enabled=enabled)
                DropdownMenu(importing,{importing=false}){
                    DropdownMenuItem(text={Text("Camera photo")},onClick={importing=false;actions.onCamera(side)})
                    DropdownMenuItem(text={Text("Image, audio or text file")},onClick={importing=false;actions.onImport(side)})
                }
            }
            HearthButton(if(speaking)"Stop" else "Read",{actions.onRead(side,value)},tone=ButtonTone.Ghost,size=ButtonSize.Small,icon=if(speaking)HearthIcons.Stop else HearthIcons.Play,enabled=speaking||enabled&&value.isNotBlank())
            HearthButton("Copy",{actions.onCopy(side,value)},tone=ButtonTone.Ghost,size=ButtonSize.Small,enabled=value.isNotBlank())
        }
    }
}
