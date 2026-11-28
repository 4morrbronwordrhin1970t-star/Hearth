package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.CredentialResolver
import com.sal7one.hearth.desktop.data.DesktopModelLibrary
import com.sal7one.hearth.desktop.data.DesktopExtensionHost
import com.sal7one.hearth.desktop.runtime.DesktopEngines
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*
import org.junit.Assume.assumeTrue
import java.awt.Color
import java.awt.Font
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.sound.sampled.AudioSystem

/** CI explicitly supplies the verified real model and a packaged Windows runtime.
 * Neither translation nor extension execution uses any network provider. */
class OfflineAcceptanceTest {
    @BeforeTest fun optIn() { assumeTrue(!System.getenv("HEARTH_ACCEPTANCE_ROOT").isNullOrBlank()) }
    private val fixtures get() = Path.of(requireNotNull(System.getenv("HEARTH_ACCEPTANCE_ROOT")))
    @Test fun nativeLatinTranslationAfterImportAndRestart() = runBlocking<Unit> {
        val root = Files.createTempDirectory("hearth-acceptance")
        try {
            val first = DesktopModelLibrary(root)
            val selection = first.importLocalModule(fixtures.resolve("opus-latin-en.zip"))
            val restarted = DesktopModelLibrary(root)
            restarted.refresh(setOf(selection.modelId))
            assertEquals(selection, restarted.installedSelection(selection.modelId))
            DesktopEngines(CredentialResolver { error("No cloud credentials during offline acceptance") }, root).use { engines ->
                val text = engines.translate("Amo linguam Latinam.", selection, "la", "en")
                println("WINDOWS_REAL_LATIN=$text")
                assertContains(text.lowercase(), "love")
                assertContains(text.lowercase(), "latin")
                assertFailsWith<IllegalArgumentException> { engines.translate("Hello", selection, "en", "la") }
            }
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun realMultilingualTranslation() = runBlocking<Unit> {
        val root = Files.createTempDirectory("hearth-multilingual")
        try {
            val library = DesktopModelLibrary(root)
            val selection = library.verify("ct2-small100-int8", fixtures.resolve("small100"))
            DesktopEngines(CredentialResolver { error("Cloud is disabled in acceptance") }, root).use { engines ->
                val cases = listOf(Triple("Bonjour le monde.","fr","en"), Triple("你好世界。","zh","en"), Triple("안녕하세요.","ko","en"), Triple("Water is necessary for life.","en","zh"))
                for ((text, source, target) in cases) {
                    val output = engines.translate(text, selection, source, target)
                    println("WINDOWS_REAL_TRANSLATION $source->$target: $output")
                    assertTrue(output.isNotBlank() && output != text)
                    if (target == "en") assertTrue(output.lowercase().contains("hello") || output.lowercase().contains("good"))
                    else assertContains(output, "水")
                }
            }
        } finally { root.toFile().deleteRecursively() }
    }
    @Test fun installedIndependentProviderRoundTrip() = runBlocking<Unit> {
        val host = DesktopExtensionHost.inspect(fixtures.resolve("cli"))
        val glossary = host.descriptor.operations.single { it.id == "latin-glossary" }
        DesktopExtensionHost.execute(host, glossary, "la", "en", "salve", null).use { assertEquals("hello", it.text) }
        val save = host.descriptor.operations.single { it.id == "save-text" }
        val inspect = host.descriptor.operations.single { it.id == "inspect-file" }
        DesktopExtensionHost.execute(host, save, "", "", "Salve, amice!", null).use { result ->
            val file = requireNotNull(result.file)
            assertEquals("Salve, amice!", Files.readString(file))
            DesktopExtensionHost.execute(host, inspect, "", "", "", file).use { assertEquals("13 bytes", it.text) }
        }
        println("PASS Windows independent native executable extension text/file round trip")
    }
    @Test fun actualOcrSpeechSynthesisAndRecognitionThroughIndependentProviders() = runBlocking<Unit> {
        val ocr = DesktopExtensionHost.inspect(fixtures.resolve("tesseract"))
        val voice = DesktopExtensionHost.inspect(fixtures.resolve("espeak-ng"))
        val speech = DesktopExtensionHost.inspect(fixtures.resolve("whisper"))
        val picture = Files.createTempFile("hearth-latin", ".png")
        try {
            val image = BufferedImage(1100, 230, BufferedImage.TYPE_INT_RGB)
            val g = image.createGraphics()
            try {
                g.color = Color.WHITE; g.fillRect(0, 0, image.width, image.height)
                g.color = Color.BLACK; g.font = Font("SansSerif", Font.BOLD, 92)
                g.drawString("SALVE AMICE", 40, 148)
            } finally { g.dispose() }
            ImageIO.write(image, "png", picture.toFile())
            DesktopExtensionHost.execute(ocr, ocr.descriptor.operations.single(), "la", "", "", picture).use {
                println("WINDOWS_REAL_OCR=${it.text}")
                assertContains(it.text.uppercase(), "SALVE"); assertContains(it.text.uppercase(), "AMICE")
            }
            for (language in listOf("la", "en", "fr", "zh", "ko")) {
                val text = mapOf("la" to "Salve, amice!", "en" to "Hello world.", "fr" to "Bonjour le monde.", "zh" to "你好世界", "ko" to "안녕하세요") .getValue(language)
                DesktopExtensionHost.execute(voice, voice.descriptor.operations.single(), "", language, text, null).use {
                    val wav = requireNotNull(it.file)
                    AudioSystem.getAudioInputStream(wav.toFile()).use { audio -> assertTrue(audio.frameLength > 2000) }
                    println("WINDOWS_REAL_TTS_$language bytes=${Files.size(wav)}")
                }
            }
            DesktopExtensionHost.execute(speech, speech.descriptor.operations.single(), "en", "", "", fixtures.resolve("speech.wav")).use {
                println("WINDOWS_REAL_ASR=${it.text}")
                assertTrue(it.text.lowercase().contains("hello") || it.text.lowercase().contains("world"))
            }
        } finally { Files.deleteIfExists(picture) }
    }
}
