package com.sal7one.transiber.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.downloads.FileDownloads
import com.sal7one.transiber.downloads.FileDownload
import com.sal7one.transiber.runtime.LocalModelPolicy
import com.sal7one.transiber.byok.ByokPolicy
import kotlinx.coroutines.*
import com.sal7one.transiber.ui.components.HearthCard
import com.sal7one.transiber.ui.theme.AppDesign
import com.sal7one.transiber.ui.components.FeatureOptionsSheet

@Composable
internal fun CompactSettingsRoot(onModels:()->Unit,onDownloads:()->Unit,onAppearance:()->Unit,onShortcuts:()->Unit,onHistory:()->Unit,onBenchmark:()->Unit,onCaption:()->Unit,onHelp:()->Unit,onSetup:()->Unit,onFeature:(SettingsLocation,SettingsFeature)->Unit){
    val context=LocalContext.current
    val zh=context.resources.configuration.locales[0].language=="zh"
    fun t(a:String,b:String)=if(zh)a else b
    var other by rememberSaveable{mutableStateOf(false)}
    var rows by remember{mutableStateOf(emptyList<FileDownload>())}
    var error by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(Unit){
        if(ByokPolicy.MODEL_DOWNLOADS)while(true){
            try{rows=withContext(Dispatchers.IO){FileDownloads(context.applicationContext).list()};error=null}
            catch(e:CancellationException){throw e}catch(e:Exception){error=e.message ?: e.toString()}
            delay(1500)
        }
    }
    androidx.activity.compose.BackHandler(other){other=false}
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(AppDesign.Dimens.SpacingMd),verticalArrangement=Arrangement.spacedBy(AppDesign.Dimens.SpacingMd)){
        if(other){
            TextButton(onClick={other=false}){Text(t("‹ 返回設定","‹ Settings"))}
            HearthCard(Modifier.fillMaxWidth()){
            SettingsLink(t("介面與導航","Interface and navigation"),"",onAppearance)
            SettingsLink(t("快捷操作","Shortcuts"),"",onShortcuts)
            SettingsLink(t("字幕偏好","Caption preferences"),"",onCaption)
            SettingsLink(t("語音與朗讀","Voice and read aloud"),""){onFeature(SettingsLocation.LOCAL,SettingsFeature.VOICES)}
            SettingsLink(t("字幕記錄","Caption history"),"",onHistory)
            if(LocalModelPolicy.allowed(context)){
                SettingsLink(t("效能測試","Performance tests"),"",onBenchmark)
                SettingsLink(t("初次配置","Setup presets"),"",onSetup)
                com.sal7one.transiber.setup.SetupModePicker()
            }
            SettingsLink(t("診斷與說明","Diagnostics and help"),"",onHelp)
            }
        }else{
            if(LocalModelPolicy.allowed(context)){
                Text(t("資源","Resources"),style=MaterialTheme.typography.titleMedium)
                HearthCard(Modifier.fillMaxWidth()){
                SettingsLink(t("模型與語言","Models and languages"),t("翻譯、語音辨識、OCR、朗讀","Translation, recognition, OCR, voice"),onModels)
                val active=rows.count{it.active};val failed=rows.count{it.failed};val paused=rows.count{it.paused}
                SettingsLink(t("下載管理","Downloads"),t("$active 進行中 · $paused 暫停 · $failed 失敗","$active active · $paused paused · $failed failed"),onDownloads)
                error?.let{Text(it,color=MaterialTheme.colorScheme.error,style=MaterialTheme.typography.labelSmall)}
                }
            }
            Text(t("應用設定","App settings"),style=MaterialTheme.typography.titleMedium)
            HearthCard(Modifier.fillMaxWidth()){
            com.sal7one.transiber.i18n.AppLanguageSettings()
            SettingsLink(t("外觀與主題","Appearance"),"",onAppearance)
            SettingsLink(t("其他設定","More settings"),"",{other=true})
            }
            if(ByokPolicy.FEATURE_BYOK)SettingsFeature.entries.forEach{feature->
                SettingsLink(feature.name,"Cloud"){onFeature(SettingsLocation.CLOUD,feature)}
            }
        }
    }
}
