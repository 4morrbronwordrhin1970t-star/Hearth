package com.sal7one.transiber.ui.resources

import com.sal7one.transiber.platform.android.resources.BundledModels

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.security.MessageDigest

/** The bundled GPL voice engine is installed through Android's own confirmation screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BundledModelActions(onVoices:()->Unit) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val chinese=context.resources.configuration.locales[0].language=="zh"
    fun t(cn:String,en:String)=if(chinese)cn else en
    var busy by remember {mutableStateOf(false)}
    var message by remember {mutableStateOf<String?>(null)}
    var revision by remember {mutableIntStateOf(0)}
    val installed=remember(revision){runCatching{context.packageManager.getPackageInfo("com.reecedunn.espeak",0)}.isSuccess}
    val activity=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){revision++}
    fun voice() {
        if(installed) {
            val launch=context.packageManager.getLaunchIntentForPackage("com.reecedunn.espeak")
            if(launch!=null) activity.launch(launch) else onVoices()
            return
        }
        if(!context.packageManager.canRequestPackageInstalls()) {
            activity.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:${context.packageName}")))
            message=t("允许安装后，再点击内置朗读。","Allow installation, then tap bundled voice again.")
            return
        }
        scope.launch {
            busy=true;message=null
            try {
                val file=withContext(Dispatchers.IO) {
                    val root=File(context.cacheDir,"bundled-voice").apply{mkdirs()}
                    val dest=File(root,"espeak.apk")
                    val digest=MessageDigest.getInstance("SHA-256")
                    try {
                        context.assets.open(BundledModels.VOICE_APK).use { input->
                            dest.outputStream().use { out->
                                val buffer=ByteArray(65536);var total=0L
                                while(true) { currentCoroutineContext().ensureActive();val n=input.read(buffer);if(n<0)break
                                    total+=n;require(total<=20L*1024*1024);digest.update(buffer,0,n);out.write(buffer,0,n) }
                            }
                        }
                        check(digest.digest().joinToString(""){"%02x".format(it)}=="0a7822fec54d7f7ae759ffedc9afeaa77f809587b171fb2101998787821ec790")
                        dest
                    } catch(e:Throwable){dest.delete();throw e}
                }
                val uri=FileProvider.getUriForFile(context,"${context.packageName}.files",file)
                activity.launch(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
            } catch(e:CancellationException){throw e}
            catch(e:Exception){message=e.message ?: e.toString()}
            finally {busy=false}
        }
    }
    Text(t("内置模型","Included models"),style=MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        TextButton(enabled=!busy,onClick={
            scope.launch {
                busy=true;message=null
                try {BundledModels.prepare(context,true){message=it};message=t("内置模型已准备完成","Included models are ready")}
                catch(e:CancellationException){throw e}
                catch(e:Exception){message=e.message ?: e.toString()}
                finally{busy=false;revision++}
            }
        }) {Text(t("恢复内置模型","Restore included models"))}
        TextButton(enabled=!busy,onClick=::voice){Text(if(installed)t("打开离线朗读","Open offline voice") else t("安装内置朗读","Install included voice"))}
        TextButton(onClick=onVoices){Text(t("朗读设置","Voice settings"))}
    }
    if(busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    message?.let {Text(it,style=MaterialTheme.typography.bodySmall)}
    if(!installed) Text(t("朗读只需确认安装内置 eSpeak，无需联网。安装后打开一次初始化声音，再在系统语音设置中选用 eSpeak。","eSpeak is included. Confirm installation, open it once to initialize voices, then select eSpeak in Android text-to-speech settings."),style=MaterialTheme.typography.bodySmall)
}
