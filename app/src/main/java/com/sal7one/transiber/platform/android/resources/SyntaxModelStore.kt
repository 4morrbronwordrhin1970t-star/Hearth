package com.sal7one.transiber.platform.android.resources

import android.content.Context
import android.net.Uri
import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.common_jni.syntax.UdpipeSyntax
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.*
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAsset
import com.sal7one.transiber.platform.android.runtime.LocalModelPolicy
import com.sal7one.transiber.platform.android.runtime.LocalWorkGate
import com.sal7one.transiber.platform.android.storage.UserPreferences
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack.asset()=DownloadAsset(id,url,bytes,sha256,bytes)
internal class SyntaxModelStore(private val context:Context){
    private val root=File(context.filesDir,"syntax-models")
    private val prefs get()=UserPreferences.store(context,"syntax-license")
    fun accepted(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack)=prefs.getBoolean(pack.id,false)
    fun accept(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack){check(prefs.edit().putBoolean(pack.id,true).commit())}
    fun file(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack)=File(root,pack.sha256+".udpipe")
    fun available()=UdpipeSyntax.available && LocalModelPolicy.allowed(context)
    fun descriptor(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack)=pack.descriptor(available())
    fun ready(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack,verifier:SetupModelVerifier):Boolean=
        available() && installed(pack,verifier)
    fun installed(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack,verifier:SetupModelVerifier):Boolean=
        accepted(pack) && runCatching{file(pack).length()==pack.bytes && verifier.inspect(file(pack),pack.sha256).sizeBytes==pack.bytes}.getOrDefault(false)
    fun requireAccepted(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack){require(accepted(pack)){"Review and accept this UDPipe model's license in Text analysis resources first"}}
    suspend fun install(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack,uri:Uri):String=
        installFrom(pack){checkNotNull(context.contentResolver.openInputStream(uri)){"Cannot open syntax model"}}
    suspend fun installFrom(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack,open:()->java.io.InputStream):String{
        require(available()){"UDPipe runtime unavailable"}
        requireAccepted(pack)
        val job=currentCoroutineContext()
        check(root.isDirectory || root.mkdirs())
        val dir=Files.createTempDirectory(root.toPath(),".import-").toFile()
        try{
            val staged=open().use{
                ModelIntegrity.stageFile(it,dir,"model.udpipe",pack.sha256,pack.bytes){job.ensureActive()}
            }
            require(staged.sizeBytes==pack.bytes)
            job.ensureActive()
            Files.move(staged.file.toPath(),file(pack).toPath(),StandardCopyOption.REPLACE_EXISTING)
            return pack.id
        }finally{dir.deleteRecursively()}
    }
    fun remove(pack:com.sal7one.hearth.core.registry.SyntaxResourceCatalog.Pack):Boolean =
        Files.deleteIfExists(file(pack).toPath())
    suspend fun analyze(input:LanguageContent,verifier:SetupModelVerifier,ids:List<String>):SyntaxAnalysis? {
        val pack=ids.asSequence().mapNotNull{SyntaxResourceCatalog.find(it)}.firstOrNull{it.language==input.language && ready(it,verifier)}?:return null
        val lease=LocalWorkGate.acquire("UDPipe syntax")
        try{
            return UdpipeSyntax.analyze(file(pack),pack.bytes,pack.sha256,input,
                LexiconSource(pack.url,pack.revision,pack.license,"und"))
        }finally{lease.close()}
    }
}

