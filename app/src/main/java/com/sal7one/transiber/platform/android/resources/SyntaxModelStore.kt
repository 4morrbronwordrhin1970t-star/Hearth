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

internal fun SyntaxResourceCatalog.Pack.asset()=DownloadAsset(id,url,bytes,sha256,bytes)
internal class SyntaxModelStore(private val context:Context){
    private val root=File(context.filesDir,"syntax-models")
    private val prefs get()=UserPreferences.store(context,"syntax-license")
    fun accepted(pack:SyntaxResourceCatalog.Pack)=prefs.getBoolean(pack.id,false)
    fun accept(pack:SyntaxResourceCatalog.Pack){check(prefs.edit().putBoolean(pack.id,true).commit())}
    fun file(pack:SyntaxResourceCatalog.Pack)=File(root,pack.sha256+".udpipe")
    fun available()=UdpipeSyntax.available && LocalModelPolicy.allowed(context)
    fun descriptor(pack:SyntaxResourceCatalog.Pack)=ModelDescriptor(pack.id,"UDPipe · "+pack.treebank,ModelCapability.TEXT_ANALYSIS,
        setOf(pack.language),"udpipe-1.4",setOf(pack.id),
        provenance=ModelProvenance(pack.url,pack.license,pack.revision,listOf(pack.asset().pin()),
            installation=ModelInstallContract("udpipe-1.4",files=listOf(ModelFileRequirement(file(pack).name,pack.bytes,pack.sha256)))),
        runtimeAvailable=available())
    fun ready(pack:SyntaxResourceCatalog.Pack,verifier:SetupModelVerifier):Boolean=
        available() && accepted(pack) && runCatching{file(pack).length()==pack.bytes && verifier.inspect(file(pack),pack.sha256).sizeBytes==pack.bytes}.getOrDefault(false)
    fun requireAccepted(pack:SyntaxResourceCatalog.Pack){require(accepted(pack)){"Review and accept this UDPipe model's license in Text analysis resources first"}}
    suspend fun install(pack:SyntaxResourceCatalog.Pack,uri:Uri):String{
        require(available()){"UDPipe runtime unavailable"}
        requireAccepted(pack)
        val job=currentCoroutineContext()
        check(root.isDirectory || root.mkdirs())
        val dir=Files.createTempDirectory(root.toPath(),".import-").toFile()
        try{
            val staged=checkNotNull(context.contentResolver.openInputStream(uri)){"Cannot open syntax model"}.use{
                ModelIntegrity.stageFile(it,dir,"model.udpipe",pack.sha256,pack.bytes){job.ensureActive()}
            }
            require(staged.sizeBytes==pack.bytes)
            job.ensureActive()
            Files.move(staged.file.toPath(),file(pack).toPath(),StandardCopyOption.REPLACE_EXISTING)
            return pack.id
        }finally{dir.deleteRecursively()}
    }
    fun remove(pack:SyntaxResourceCatalog.Pack):Boolean =
        Files.deleteIfExists(file(pack).toPath())
    suspend fun analyze(input:LanguageContent,verifier:SetupModelVerifier,ids:List<String>):SyntaxAnalysis? {
        val pack=SyntaxResourceCatalog.packs.firstOrNull{it.id in ids && it.language==input.language && ready(it,verifier)}?:return null
        val lease=LocalWorkGate.acquire("UDPipe syntax")
        try{
            return UdpipeSyntax.analyze(file(pack),pack.bytes,pack.sha256,input,
                LexiconSource(pack.url,pack.revision,pack.license,"und"))
        }finally{lease.close()}
    }
}

