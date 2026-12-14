package com.sal7one.common_jni.translation

/** Exercise the actually linked desktop JNI; real-token counting requires verified GGUF. */
fun main(args:Array<String>){
    System.setProperty("hearth.native.dir",args[0])
    check(LocalTranslationNative.promptProtocolVersion()==LocalTranslationNative.PROTOCOL_VERSION)
    val invalid=runCatching{LocalTranslationNative.measurePrompt(0,"test".toByteArray(),"test".toByteArray())}.exceptionOrNull()
    check(invalid is RuntimeException && invalid.message?.contains("closed")==true)
    println("PASS: linked runtime exports and calls measurePrompt; invalid handle rejected")
    if(args.size==1)return
    val file=java.io.File(args[1])
    val expected="dc5f44fcf1fa496ee7ad725982c0c8c553a4de00259b53af84c4b89fb0c06699"
    check(file.length()==1133080448L)
    val digest=java.security.MessageDigest.getInstance("SHA-256")
    file.inputStream().use{stream->
        val buffer=ByteArray(1024*1024)
        while(true){val count=stream.read(buffer);if(count<0)break;digest.update(buffer,0,count)}
    }
    check(digest.digest().joinToString(""){"%02x".format(it)}==expected)
    val handle=LocalTranslationNative.createWithBackend(file.absolutePath.toByteArray(),0,2,0,0)
    check(handle!=0L)
    try{
        val source="The museum opens at nine."
        val prompt="Translate the following text into Chinese. Note that you should only output the translated result without any additional explanation:\n\n$source"
        val measured=LocalTranslationNative.measurePrompt(handle,prompt.toByteArray(),source.toByteArray())
        check(measured.size==4 && measured[0]>measured[1] && measured[2]>=measured[0]+measured[3])
        println("REAL GGUF TOKEN BUDGET "+measured.toList())
        val result=LocalTranslationNative.translate(handle,prompt.toByteArray()).toString(Charsets.UTF_8)
        check(result.isNotBlank())
        println("REAL GGUF TRANSLATION "+result)
    }finally{LocalTranslationNative.destroy(handle)}
}
