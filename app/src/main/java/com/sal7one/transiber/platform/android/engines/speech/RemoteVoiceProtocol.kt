package com.sal7one.transiber.platform.android.engines.speech

import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class RemoteVoiceClient(private val enabled: Boolean = ByokPolicy.FEATURE_BYOK) : AutoCloseable {
    private val client=OkHttpClient.Builder().connectTimeout(20,TimeUnit.SECONDS).readTimeout(120,TimeUnit.SECONDS).callTimeout(150,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
    private val lock=Any()
    private var closed=false
    private var active: Call?=null
    suspend fun execute(request: Request,key: String="",audio: Boolean=false): ByteArray {
        check(enabled){"Network voices are unavailable in the offline build"}
        val call=synchronized(lock){check(!closed){"Voice connection is closed"};check(active==null){"Voice request already in progress"};client.newCall(request).also {active=it}}
        return try {suspendCancellableCoroutine {continuation ->
            continuation.invokeOnCancellation {call.cancel()}
            call.enqueue(object:Callback {
                override fun onFailure(call: Call,e: IOException){if(continuation.isActive)continuation.resumeWithException(e)}
                override fun onResponse(call: Call,response: Response){
                    try {response.use {r ->
                        val bound=if(r.isSuccessful && audio)12*1024*1024 else 65536
                        val body=r.body ?: error("Voice server returned no body")
                        require(body.contentLength()<=bound){"Voice response exceeds size limit"}
                        val out=java.io.ByteArrayOutputStream();body.byteStream().use {input ->val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;require(out.size()+n<=bound){"Voice response exceeds size limit"};out.write(b,0,n)}}
                        val bytes=out.toByteArray()
                        if(!r.isSuccessful)error("Voice server HTTP ${r.code}: "+bytes.toString(Charsets.UTF_8).let {if(key.isBlank())it else it.replace(key,"<redacted>")})
                        if(continuation.isActive)continuation.resume(bytes)
                    }}catch(e: Exception){if(continuation.isActive)continuation.resumeWithException(e)}
                }
            })
        }}finally {synchronized(lock){if(active===call)active=null}}
    }
    override fun close(){synchronized(lock){closed=true;active?.cancel()}}
}
