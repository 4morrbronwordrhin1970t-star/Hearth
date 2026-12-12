package com.sal7one.common_jni.syntax

import com.sal7one.hearth.desktop.runtime.DesktopNativeLibraries
import com.sal7one.hearth.core.registry.SyntaxResourceCatalog
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.LinkOption
import java.security.MessageDigest

internal object UdpipeNative {
    init { DesktopNativeLibraries.load("hearth_udpipe") }
    external fun protocolVersion():Int
    external fun analyze(path:ByteArray,text:ByteArray):ByteArray
}

/** Same JNI implementation and CoNLL-U parser as Android, verified desktop bundle. */
object DesktopUdpipe {
    val available:Boolean by lazy{runCatching{UdpipeNative.protocolVersion()==1}.getOrDefault(false)}
    suspend fun analyze(pack:SyntaxResourceCatalog.Pack,path:Path,input:LanguageContent):SyntaxAnalysis=withContext(Dispatchers.IO){
        require(input.final && input.language==pack.language && input.text.isNotBlank() && input.text.length<=UnderstandingPrompt.MAX_INPUT)
        check(available){"UDPipe native runtime unavailable"}
        require(Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS) && Files.size(path)==pack.bytes){"UDPipe model size mismatch"}
        val job=currentCoroutineContext()
        val hash=MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use{stream->
            val buffer=ByteArray(65536)
            while(true){job.ensureActive();val n=stream.read(buffer);if(n<0)break;hash.update(buffer,0,n)}
        }
        require(hash.digest().joinToString(""){"%02x".format(it)}==pack.sha256){"UDPipe model checksum mismatch"}
        job.ensureActive()
        val result=UdpipeNative.analyze(path.toAbsolutePath().toString().toByteArray(Charsets.UTF_8),input.text.toByteArray(Charsets.UTF_8))
        job.ensureActive()
        ConlluReader.parse(result.toString(Charsets.UTF_8),LexiconSource(pack.url,pack.revision,pack.license,"und"))
    }
}
