package com.sal7one.transiber.extensions

import com.sal7one.transiber.platform.android.extensions.AndroidExtensionHost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.content.pm.PackageManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.sal7one.common_jni.translation.Ct2Archive
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.common_jni.translation.Ct2TranslationSession
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.transiber.platform.android.resources.ocr.OcrModels
import com.sal7one.transiber.platform.android.resources.ocr.OcrCatalog
import com.sal7one.transiber.platform.android.resources.translation.Ct2Package
import com.sal7one.common_jni.engine.whisper.WhisperEngine
import com.sal7one.common_jni.model.SttConfig
import com.sal7one.common_jni.model.LanguageConfig
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Before
import org.junit.Assume.assumeTrue
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Runs the real host, independently installed provider, and native engines on Android.
 * Fixtures are copied into the disposable emulator's app-private storage by CI. */
@RunWith(AndroidJUnit4::class)
class OfflineAcceptanceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val fixtures get() = File(context.filesDir, "acceptance")
    @Before fun optIn() { assumeTrue(InstrumentationRegistry.getArguments().getString("hearthAcceptance") == "1") }

    @Test fun separateProviderExecutesWithNoNetworkPermission() = runBlocking<Unit> {
        assertEquals(PackageManager.PERMISSION_DENIED, context.checkSelfPermission("android.permission.INTERNET"))
        val provider = AndroidExtensionHost.discover(context).single { it.component.packageName == "org.hearth.extensions.example" }
        assertTrue(provider.signerSha256.isNotEmpty())
        val d = AndroidExtensionHost.describe(context, provider)
        assertTrue(d.operations.any { it.kind == "tts" })
        val glossary = d.operations.single { it.id == "latin-glossary" }
        AndroidExtensionHost.execute(context, provider, d, glossary, "la", "en", "salve", null).use {
            assertEquals("hello", it.text)
            assertNull(it.file)
        }
        val save = d.operations.single { it.id == "save-text" }
        val read = d.operations.single { it.id == "inspect-file" }
        AndroidExtensionHost.execute(context, provider, d, save, "", "", "Salve, amice!", null).use { result ->
            val file = requireNotNull(result.file)
            assertEquals("Salve, amice!", file.readText())
            AndroidExtensionHost.execute(context, provider, d, read, "", "", "", null, file).use {
                assertEquals("13 bytes", it.text)
            }
        }
        println("PASS independent APK Messenger IPC, UTF-8 file output/input, Latin language declaration, signer identity")
    }

    @Test fun installedOpenSourceVoiceProducesActualWav() = runBlocking<Unit> {
        val provider = AndroidExtensionHost.discover(context).single { it.component.packageName == "org.hearth.extensions.example" }
        val descriptor = AndroidExtensionHost.describe(context, provider)
        val operation = descriptor.operations.single { it.id == "speak-local" }
        AndroidExtensionHost.execute(context, provider, descriptor, operation, "", "la", "Salve, amice!", null).use { result ->
            val audio = requireNotNull(result.file)
            val bytes = audio.readBytes()
            assertTrue(bytes.size > 44)
            assertEquals("RIFF", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
            assertEquals("WAVE", bytes.copyOfRange(8, 12).toString(Charsets.US_ASCII))
            println("ANDROID_REAL_TTS_LATIN bytes=${bytes.size}")
        }
    }

    @Test fun realLatinPackageAndArchitectureSpecificInference() = runBlocking<Unit> {
        val packageFile = File(fixtures, "opus-latin-en.zip")
        assertTrue(packageFile.isFile)
        val parent = File(context.cacheDir, "acceptance-ct2").apply { mkdirs() }
        try {
            val (spec, root) = packageFile.inputStream().use { Ct2Archive.stage(parent, it, allowLocal = true) }
            assertTrue(spec.supports("la", "en"))
            spec.verify(root)
            Ct2Catalog.registerLocal(spec)
            assertEquals(spec.id, Ct2Catalog.find(spec.id)?.id)
            if (Ct2Package.runtimeSupported()) {
                Ct2TranslationSession.open(root, spec).use { engine ->
                    val result = engine.translate("Amo linguam Latinam.", TranslationDirection("la", "en"))
                    assertTrue(result.lowercase().contains("latin"))
                    assertTrue(result.lowercase().contains("love"))
                    println("PASS Android ARM64 native Latin translation: $result")
                }
            } else println("PASS real CT2 import/integrity/registration; native CT2 not available on this emulator ABI (ARM64 only)")
        } finally { parent.deleteRecursively() }
    }

    @Test fun realPaddleOcrReadsLatinPrintedText() {
        val directory = File(context.cacheDir, "acceptance-ocr").apply { mkdirs() }
        try {
            val models = OcrModels(directory)
            val profile = OcrCatalog.profile("latin")
            for (asset in profile.assets) File(fixtures, asset.installedFilename).inputStream().use { models.import(it, asset) }
            val bitmap = Bitmap.createBitmap(960, 220, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap); canvas.drawColor(Color.WHITE)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK; textSize = 76f; typeface = Typeface.create("sans-serif", Typeface.BOLD)
            }
            canvas.drawText("SALVE AMICE", 36f, 130f, paint)
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            models.open(context, profile).use { engine ->
                val result = engine.recognize(pixels, bitmap.width, bitmap.height, 960).joinToString(" ") { it.text }
                println("ANDROID_REAL_OCR=$result")
                assertTrue(result.uppercase().contains("SALVE"))
                assertTrue(result.uppercase().contains("AMICE"))
            }
            bitmap.recycle()
        } finally { directory.deleteRecursively() }
    }

    @Test fun realWhisperRecognizesSpeech() = runBlocking<Unit> {
        val weights = File(fixtures, "ggml-tiny.en-q5_1.bin")
        val pcm = File(fixtures, "speech.pcm").readBytes()
        assertTrue(pcm.size >= 16000)
        val samples = ShortArray(pcm.size / 2)
        ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        val engine = WhisperEngine()
        try {
            engine.initialize(weights.absolutePath, SttConfig.forBatch().copy(
                language = LanguageConfig.Specific("en"), numThreads = 2,
                modelSha256 = "c77c5766f1cef09b6b7d47f21b546cbddd4157886b3b5d6d4f709e91e66c7c2b",
            )).getOrThrow()
            val result = engine.transcribeBatch(samples, 16000, null).getOrThrow().fullText
            println("ANDROID_REAL_ASR=$result")
            assertTrue(result.lowercase().contains("hello") || result.lowercase().contains("world"))
        } finally { engine.release() }
    }
}
