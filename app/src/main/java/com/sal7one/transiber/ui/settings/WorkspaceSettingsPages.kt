package com.sal7one.transiber.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.platform.android.storage.UserPreferences
import com.sal7one.transiber.platform.android.storage.translation.TypedTranslationSettings
import com.sal7one.transiber.ui.workspace.rememberTypedTranslationPreferences
import kotlinx.coroutines.*
import java.io.File

@Composable
internal fun WorkspaceUsagePreferences(){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    val p=rememberTypedTranslationPreferences()
    SettingsSection{
        SettingsHeading(t("翻譯","Translation"),t("新輸入文字的預設行為","Default behavior for new input"))
        PreferenceSwitch(t("自動翻譯","Translate automatically"),p.automatic){TypedTranslationSettings.automatic(context,it)}
        PreferenceSwitch(t("自動朗讀譯文","Read translations aloud"),p.autoRead){TypedTranslationSettings.autoRead(context,it)}
        PreferenceSwitch(t("儲存翻譯記錄","Save translation history"),p.saveHistory){TypedTranslationSettings.saveHistory(context,it)}
        Text(t("工作區字數上限","Workspace text limit"))
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            listOf(3000,6000,12000).forEach{n->FilterChip(p.inputLimit==n,{TypedTranslationSettings.inputLimit(context,n)},label={Text(n.toString())})}
        }
    }
    val conv=remember{UserPreferences.store(context,"conversation-options")}
    val values by remember{UserPreferences.values(context,"conversation-options")}.collectAsState(initial=conv.all)
    SettingsSection{
        SettingsHeading(t("對話","Conversation"),t("對話與面對面模式共用","Shared by both conversation layouts"))
        PreferenceSwitch(t("自動朗讀譯文","Read translations aloud"),values["auto_speech"] as? Boolean ?: false){conv.edit().putBoolean("auto_speech",it).apply()}
        PreferenceSwitch(t("保持螢幕開啟","Keep screen awake"),values["keep_awake"] as? Boolean ?: true){conv.edit().putBoolean("keep_awake",it).apply()}
        PreferenceSwitch(t("顯示原文","Show original in face to face"),values["face_original"] as? Boolean ?: false){conv.edit().putBoolean("face_original",it).apply()}
        PreferenceSwitch(t("預設儲存新對話","Save new conversations by default"),values["save"] as? Boolean ?: true){conv.edit().putBoolean("save",it).apply()}
        Text(t("調整儲存偏好不會刪除先前的對話。","Changing the save preference does not delete past conversations."),style=MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun PreferenceSwitch(title:String,value:Boolean,change:(Boolean)->Unit){
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
        Text(title,Modifier.weight(1f))
        Switch(value,change)
    }
}

@Composable
internal fun WorkspaceDataSettings(onDownloads:()->Unit,onModels:()->Unit,onHistory:()->Unit,onBundles:()->Unit){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    data class Usage(val models:Long,val history:Long,val cache:Long,val free:Long)
    var usage by remember{mutableStateOf<Usage?>(null)}
    var error by remember{mutableStateOf<String?>(null)}
    var refresh by remember{mutableIntStateOf(0)}
    fun size(file:File)=if(!file.exists())0L else file.walkTopDown().filter{it.isFile}.sumOf{it.length()}
    LaunchedEffect(refresh){
        try{usage=withContext(Dispatchers.IO){
            val dirs=context.filesDir.listFiles().orEmpty().filter{it.name.endsWith("-models")||it.name.contains("model",true)}
            Usage(dirs.sumOf(::size),size(context.noBackupFilesDir),size(context.cacheDir),com.sal7one.transiber.platform.android.resources.downloads.DownloadStorage.available(context))
        }}catch(e:CancellationException){throw e}catch(e:Exception){error=e.message}
    }
    fun bytes(n:Long)=if(n>=1024L*1024*1024)String.format(java.util.Locale.ROOT,"%.2f GiB",n/1073741824.0)else String.format(java.util.Locale.ROOT,"%.1f MiB",n/1048576.0)
    SettingsSection{
        SettingsHeading(t("儲存空間","Storage"),t("裝置上的資料與模型","On-device data and models"))
        usage?.let{u->
            Text(t("內部模型目錄：","Internal model folders: ")+bytes(u.models))
            Text(t("私人資料目錄：","Private data directory: ")+bytes(u.history))
            Text(t("暫存：","Cache: ")+bytes(u.cache))
            Text(t("下載位置可用空間：","Available download space: ")+bytes(u.free))
        } ?: LinearProgressIndicator(Modifier.fillMaxWidth())
        error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        TextButton(onClick={refresh++}){Text(t("更新用量","Refresh usage"))}
        SettingsLink(t("管理已安裝模型","Manage installed models"),t("依語言與能力檢視及刪除","View and remove by language and capability"),onModels)
        SettingsLink(t("下載管理","Downloads"),t("傳輸進度、下載位置及暫存檔案","Transfers, destination and partial downloads"),onDownloads)
        SettingsLink(t("管理歷史記錄","Manage history"),t("逐項或批次選取刪除","Select individual records or groups"),onHistory)
    }
    SettingsSection{
        SettingsHeading(t("匯入與匯出設定","Import and export setup"),t("預覽後才套用；不包含原文、歷史記錄或 API 金鑰","Preview before applying; excludes text, history and API keys"))
        com.sal7one.transiber.ui.settings.setup.PortableSetupUi(onModels,onModels,onModels,onDownloads)
    }
}

@Composable
internal fun WorkspaceAdvancedSettings(onSpeech:()->Unit,onTranslation:()->Unit,onOcr:()->Unit,onVoice:()->Unit,onModels:()->Unit,onBenchmark:()->Unit,onFiles:()->Unit,onShortcuts:()->Unit,onBundles:()->Unit,onCaptions:()->Unit,onHelp:()->Unit){
    val zh=LocalContext.current.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    SettingsSection{
        SettingsHeading(t("能力配置","Capability configuration"),t("引擎與模型的進階選項","Advanced engine and model options"))
        SettingsLink(t("語音辨識","Speech recognition"),t("模型、音訊及辨識窗口","Models, audio and recognition windows"),onSpeech)
        SettingsLink(t("翻譯","Translation"),t("模型、加速及語言方向","Models, acceleration and language directions"),onTranslation)
        SettingsLink(t("圖片辨識","Image recognition"),t("OCR 模型與版面","OCR models and page layout"),onOcr)
        SettingsLink(t("朗讀","Read aloud"),t("語音引擎、模型及發音人","Voice engines, models and speakers"),onVoice)
        SettingsLink(t("字幕進階設定","Advanced captions"),t("音訊、輸出與浮動視窗","Audio, output and overlay"),onCaptions)
    }
    SettingsSection{
        SettingsHeading(t("維護工具","Maintenance"),t("需要時才使用","Use when needed"))
        SettingsLink(t("進階模型管理","Advanced model management"),"",onModels)
        SettingsLink(t("模型效能測試","Model benchmarks"),"",onBenchmark)
        SettingsLink(t("檔案任務與擴充","File tasks and extensions"),"",onFiles)
        SettingsLink(t("快捷方式","Shortcuts"),"",onShortcuts)
        SettingsLink(t("設定預設組合","Setup presets"),"",onBundles)
        SettingsLink(t("說明與診斷","Help and diagnostics"),"",onHelp)
    }
}
