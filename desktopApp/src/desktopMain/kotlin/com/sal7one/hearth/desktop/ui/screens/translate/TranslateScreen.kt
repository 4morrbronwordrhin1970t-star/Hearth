package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.icons.HearthIcons
import com.sal7one.hearth.desktop.ui.shell.PageScaffold
import com.sal7one.hearth.desktop.ui.theme.HearthType

/** Both panels are editors; direction belongs to the most recent input, never the screen order. */
@Composable
internal fun TranslateScreen(state:TranslateState,draft:String="",actions:TranslateActions,
    modifier:Modifier=Modifier,setup:@Composable ()->Unit={},activeSide:Int=0,
    onPanelEdit:(Int,String)->Unit={_,_->},automatic:Boolean=true,recordingSide:Int?=null,speakingSide:Int?=null,
    editable:Boolean=true,flipped:Boolean=false,conversation:Boolean=false,history:@Composable ()->Unit={},onAnalyzeSelection:((com.sal7one.hearth.core.workspace.WorkspacePassage)->Unit)?=null) {
    PageScaffold(modifier,bottom=40){
        PageHeader(eyebrow=TranslateCopy.EYEBROW,title=if(conversation)"Conversation" else "Translate",lede="Type, speak or import on either side.",
            actions={Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                HearthButton(if(conversation)"Translation workspace" else "Conversation",actions.onConversation,tone=ButtonTone.Ghost,enabled=!state.busy)
                HearthButton("Screen translation",actions.onReading,tone=ButtonTone.Ghost,icon=HearthIcons.Display,enabled=!state.busy)
                HearthButton("Live captions",actions.onOpenCaptions,tone=ButtonTone.Ghost,enabled=!state.busy)
            }})
        state.error?.let{Banner(it,tone=BannerTone.Err);Spacer(Modifier.height(12.dp))}
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(16.dp)){
            for(side in 0..1)TranslationWorkspacePanel(side,
                if(side==0)state.languages.source else state.languages.target,
                if(side==0)state.languages.sources else state.languages.targets,
                if(side==activeSide)draft else state.translated,
                editable=editable,enabled=!state.busy,recording=recordingSide==side,speaking=speakingSide==side,actions=actions,
                onEdit={onPanelEdit(side,it)},modifier=Modifier.weight(1f).fillMaxHeight(),rotated=flipped&&side==0,onAnalyzeSelection=onAnalyzeSelection.takeIf{!conversation && side==activeSide})
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically){
            HearthButton("Swap",actions.onSwapLanguages,tone=ButtonTone.Secondary,icon=HearthIcons.Swap,enabled=editable)
            Text("Translate as I type",style=HearthType.small)
            Switch(automatic,actions.onAutomatic)
            Spacer(Modifier.weight(1f))
            if(state.busy)HearthButton("Cancel",actions.onCancel,tone=ButtonTone.Ghost)
            if(!automatic)HearthButton(TranslateCopy.TRANSLATE,{actions.onTranslate(draft)},tone=ButtonTone.Primary,
                enabled=state.ready&&!state.busy&&draft.isNotBlank(),icon=HearthIcons.ArrowRight,iconAfter=true)
        }
        state.readinessIssue?.let{Banner(it,tone=BannerTone.Warn);Spacer(Modifier.height(12.dp))}
        setup()
        if(conversation)history()
    }
}
