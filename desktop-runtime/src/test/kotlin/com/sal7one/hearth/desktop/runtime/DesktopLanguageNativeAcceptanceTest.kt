package com.sal7one.hearth.desktop.runtime

import com.sal7one.common_jni.translation.LocalTranslationNative
import com.sal7one.hearth.core.CredentialResolver
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Assert.*
import java.nio.file.Files
import java.nio.file.Path

/** Opt-in against the real, fully linked native bundle. No fabricated weights. */
class DesktopLanguageNativeAcceptanceTest {
    @Test fun linkedCpuLibraryRejectsInvalidModelsAndHandles(){
        val dir=System.getenv("HEARTH_LANGUAGE_NATIVE_DIR")
        assumeTrue("Set HEARTH_LANGUAGE_NATIVE_DIR to the built bundle",!dir.isNullOrBlank())
        System.setProperty("hearth.native.dir",Path.of(checkNotNull(dir)).toAbsolutePath().toString())
        assertEquals(LocalTranslationNative.PROTOCOL_VERSION,LocalTranslationNative.promptProtocolVersion())
        assertEquals(1,LocalTranslationNative.understandingProtocolVersion())
        val root=Files.createTempDirectory("hearth-native-acceptance-")
        try{
            DesktopEngines(CredentialResolver{error("No network credentials")},root).use{engines->
                assertTrue(engines.understandingAvailable)
                assertTrue(engines.capabilities().any{it.id=="llama-translation-local" && it.available})
            }
            val missing=root.resolve("missing.gguf").toString().toByteArray(Charsets.UTF_8)
            val corrupt=root.resolve("corrupt.gguf")
            Files.write(corrupt,byteArrayOf(0,1,2,3,4,5,6,7))
            for(mode in listOf(0,4)){
                val missingError=runCatching{LocalTranslationNative.createWithBackend(missing,mode,2,0,0)}.exceptionOrNull()
                assertTrue("Missing model must fail in mode $mode",missingError is RuntimeException)
                val invalidError=runCatching{LocalTranslationNative.createWithBackend(corrupt.toString().toByteArray(Charsets.UTF_8),mode,2,0,0)}.exceptionOrNull()
                assertTrue("Invalid model must fail in mode $mode",invalidError is RuntimeException)
            }
            val closed=runCatching{LocalTranslationNative.translate(0,"hello".toByteArray())}.exceptionOrNull()
            assertTrue(closed is RuntimeException && closed.message.orEmpty().contains("closed"))
            LocalTranslationNative.cancel(0)
            LocalTranslationNative.destroy(0)
            println("Actual linked llama JNI: protocol, missing/corrupt model, closed handle, cancellation PASS")
        }finally{root.toFile().deleteRecursively()}
    }
}
