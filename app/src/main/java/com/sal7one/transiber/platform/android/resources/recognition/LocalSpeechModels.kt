package com.sal7one.transiber.platform.android.resources.recognition

import com.sal7one.transiber.platform.android.storage.captions.CaptionEngineChoice

import com.sal7one.common_jni.model.ModelIntegrity
import com.sal7one.common_jni.speech.*
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlinx.coroutines.CancellationException

/** Owns immutable app-private installs; all filesystem work belongs on an IO dispatcher. */
internal class LocalSpeechModels(private val root: File) {
    private fun directories(): List<File> = root.listFiles().orEmpty()
        .filter { it.isDirectory && validId(it.name) }
        .sortedBy { it.name }

    private fun read(directory: File): LocalSpeechModel {
        val manifest = File(directory, SpeechModelPackage.MANIFEST)
        require(manifest.length() in 1..65536) { "Missing or oversized ${manifest.path}" }
        val profile = SpeechProfile.fromId(JSONObject(manifest.readText()).getString("profile"))
        return LocalSpeechModel(directory.name, profile, directory)
    }

    fun list(): List<LocalSpeechModel> = directories().map(::read)

    /** Browsers retain healthy installs while surfacing each damaged package's real error. */
    fun inspect(): LocalSpeechModelSnapshot {
        val models = mutableListOf<LocalSpeechModel>()
        val issues = mutableListOf<String>()
        directories().forEach { directory ->
            try { models += read(directory) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { issues += "${directory.name}: ${e.message ?: e.toString()}" }
        }
        return LocalSpeechModelSnapshot(models, issues)
    }

    fun select(engine: CaptionEngineChoice, id: String): LocalSpeechModel {
        if (id.isNotBlank()) {
            check(validId(id)) { "Invalid speech model identity: $id" }
            val directory = File(root, id)
            check(directory.isDirectory) { "Selected ${engine.label} package is missing: $id. Select an imported model again." }
            return read(directory).also { model ->
                check(model.profile.backend == engine.speechBackend) { "Selected speech package belongs to a different engine: $id" }
                SpeechAbiPolicy.requireSupported(model.profile)
            }
        }
        val candidates = list().filter { it.profile.backend == engine.speechBackend }
        return (candidates.firstOrNull()
            ?: error("No ${engine.label} model installed. Open Models to download or import it.")).also { SpeechAbiPolicy.requireSupported(it.profile) }
    }

    /** ZIP contents must have hearth-speech.json at the root. No temporary extracted tree is selectable. */
    fun importZip(input: InputStream, checkActive: () -> Unit = {}): LocalSpeechModel {
        val stagingRoot = File(root, ".staging").apply { mkdirs() }
        val workRoot = File(stagingRoot, UUID.randomUUID().toString()).apply { check(mkdir()) }
        try {
            val staged = ModelIntegrity.stageDirectory(workRoot, "package") { sink ->
                ZipInputStream(input).use { zip ->
                    var entries = 0
                    while (true) {
                        checkActive()
                        val entry = zip.nextEntry ?: break
                        require(++entries <= 2000) { "Speech archive exceeds 2000 entries" }
                        if (entry.isDirectory) sink.addDirectory(entry.name.trimEnd('/'))
                        else sink.addFile(entry.name, object : java.io.FilterInputStream(zip) {
                            override fun read(b: ByteArray, off: Int, len: Int): Int {
                                checkActive(); return super.read(b, off, len)
                            }
                        })
                        zip.closeEntry()
                    }
                }
            }
            checkActive()
            val verified = SpeechModelPackage.verify(staged.file)
            SpeechAbiPolicy.requireSupported(verified.profile)
            checkActive()
            val id = "speech-${UUID.randomUUID()}"
            val destination = File(root, id)
            Files.move(staged.file.toPath(), destination.toPath())
            return LocalSpeechModel(id, verified.profile, destination)
        } finally { workRoot.deleteRecursively() }
    }

    fun installPublisher(input: InputStream, source: com.sal7one.transiber.platform.android.registry.recognition.SpeechDownload, downloadId: Long,
        checkActive: () -> Unit = {}): LocalSpeechModel {
        SpeechAbiPolicy.requireSupported(source.profile)
        val id = "speech-${UUID.nameUUIDFromBytes("download-$downloadId".toByteArray())}"
        val destination = File(root, id)
        val receipts = com.sal7one.transiber.platform.android.resources.recognition.PublisherSpeechReceipts(root)
        if (destination.isDirectory) {
            val verified = runCatching { SpeechModelPackage.verify(destination) }.getOrNull()
            if (verified != null) {
                require(verified.profile == source.profile) { "Installed download profile differs" }
                if (receipts.matches(id, source, verified.manifestSha256)) return LocalSpeechModel(id, verified.profile, destination)
            }
        }
        // Reuse the job's staging path so a killed process cannot leave a second
        // partially extracted model behind when that download is retried.
        val work = File(root, ".staging/publisher-$downloadId")
        check(!work.exists() || work.deleteRecursively()) { "Cannot clear interrupted model installation" }
        check(work.mkdirs()) { "Cannot create model installation staging directory" }
        try {
            val staged = com.sal7one.transiber.platform.android.resources.recognition.PublisherSpeechPackage.stage(input, source, work, checkActive)
            checkActive()
            val damaged = File(root, ".damaged-${UUID.randomUUID()}")
            if (destination.exists()) Files.move(destination.toPath(), damaged.toPath())
            try { Files.move(staged.toPath(), destination.toPath()) }
            catch (e: Exception) {
                if (damaged.exists()) Files.move(damaged.toPath(), destination.toPath())
                throw e
            }
            damaged.deleteRecursively()
            receipts.record(id, source, ModelIntegrity.inspect(File(destination, SpeechModelPackage.MANIFEST)).digest.hex)
            return LocalSpeechModel(id, source.profile, destination)
        } finally { work.deleteRecursively() }
    }

    /** Stable package identity plus atomic replacement; a decoder alone is never selectable. */
    fun installComponents(source: com.sal7one.transiber.platform.android.resources.recognition.SpeechComponentGroup,
        open: (com.sal7one.transiber.platform.android.resources.recognition.SpeechComponent) -> InputStream,
        checkActive: () -> Unit = {}): LocalSpeechModel {
        SpeechAbiPolicy.requireSupported(source.profile)
        val id = "speech-${UUID.nameUUIDFromBytes("components-${source.id}".toByteArray())}"
        val destination = File(root, id)
        if (destination.isDirectory && runCatching { SpeechComponentVerification.matches(read(destination), source, true) }.getOrDefault(false))
            return read(destination).also { checkActive() }
        val work = File(root, ".staging/components-${source.id}")
        check(!work.exists() || work.deleteRecursively()) { "Cannot clear interrupted speech component installation" }
        check(work.mkdirs()) { "Cannot create speech component staging directory" }
        try {
            val staged = com.sal7one.transiber.platform.android.resources.recognition.SpeechComponentPackage.stage(source, work, open, checkActive)
            checkActive()
            val damaged = File(root, ".damaged-${UUID.randomUUID()}")
            if (destination.exists()) Files.move(destination.toPath(), damaged.toPath())
            try { Files.move(staged.toPath(), destination.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
            catch (e: Exception) {
                if (damaged.exists()) Files.move(damaged.toPath(), destination.toPath())
                throw e
            }
            damaged.deleteRecursively()
            return LocalSpeechModel(id, source.profile, destination)
        } finally { work.deleteRecursively() }
    }

    private fun validId(id: String) = id.matches(Regex("speech-[0-9a-f-]{36}"))
}
