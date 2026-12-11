package com.sal7one.common_jni.syntax

import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

internal object UdpipeNative {
    init{System.loadLibrary("hearth_udpipe")}
    external fun protocolVersion():Int
    external fun analyze(path:ByteArray,text:ByteArray):ByteArray
}

/** A bounded one-shot native parse. The native stack owns and destroys the model;
 * cancellation suppresses stale output even when a current parse must finish. */
object UdpipeSyntax {
    val available:Boolean by lazy{try{UdpipeNative.protocolVersion()==1}catch(_:LinkageError){false}}
    suspend fun analyze(file:File,bytes:Long,sha256:String,input:LanguageContent,source:LexiconSource):SyntaxAnalysis=withContext(Dispatchers.IO){
        require(input.final && input.text.isNotBlank() && input.text.length<=UnderstandingPrompt.MAX_INPUT)
        check(available){"UDPipe native runtime unavailable"}
        check(file.length()==bytes){"UDPipe model size mismatch"}
        val job=currentCoroutineContext()
        ModelIntegrity.inspect(file,sha256)
        job.ensureActive()
        val raw=UdpipeNative.analyze(file.absolutePath.toByteArray(Charsets.UTF_8),input.text.toByteArray(Charsets.UTF_8))
        job.ensureActive()
        ConlluReader.parse(raw.toString(Charsets.UTF_8),source)
    }
}

