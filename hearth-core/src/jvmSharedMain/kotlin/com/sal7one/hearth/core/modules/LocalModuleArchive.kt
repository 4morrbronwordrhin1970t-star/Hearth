package com.sal7one.hearth.core.modules

import kotlinx.serialization.json.*
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipInputStream

/**
 * Data-only, offline extension package. Engines are explicit, versioned adapters;
 * a package cannot execute code, select an arbitrary native library or fetch dependencies.
 * The manifest pins the bytes provided by the importing user, not a publisher identity.
 */
data class LocalModuleFile(val name: String, val bytes: Long, val sha256: String)

data class LocalModuleManifest(
    val id: String, val label: String, val kind: String, val adapter: String,
    val sources: Set<String>, val targets: Set<String>,
    val files: List<LocalModuleFile>, val license: String, val origin: String,
) {
    fun verify(root: File, checkActive: () -> Unit = {}) {
        val stored = LocalModuleArchive.readManifest(root)
        require(stored == this) { "Local module manifest changed: $id" }
        LocalModuleArchive.checkInventory(root, this)
        for (part in files) {
            checkActive()
            val hash = MessageDigest.getInstance("SHA-256")
            File(root, part.name).inputStream().buffered().use { input ->
                val buffer = ByteArray(65536)
                var count = 0L
                while (true) {
                    checkActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    count = Math.addExact(count, n.toLong())
                    require(count <= part.bytes) { "Module file exceeds its pin: ${part.name}" }
                    hash.update(buffer, 0, n)
                }
                require(count == part.bytes && hash.digest().joinToString("") { "%02x".format(it) } == part.sha256) {
                    "Module file failed SHA-256 verification: ${part.name}"
                }
            }
        }
    }
}

/** The registry can grow by adding an adapter, without changing the archive protocol. */
interface LocalModuleAdapter {
    val id: String
    val kind: String
    fun validate(manifest: LocalModuleManifest)
}

object LocalModuleAdapters {
    const val CT2_MARIAN = "ct2-marian-v1"
    const val CT2_LATIN = "ct2-marian-latin-v1"
    fun ct2Mode(adapter: String): Int = when(adapter) { CT2_MARIAN -> 0; CT2_LATIN -> 6; else -> error("Not a CT2 adapter") }
    private val vocabulary = setOf("shared_vocabulary.json", "shared_vocabulary.txt",
        "source_vocabulary.json", "source_vocabulary.txt", "target_vocabulary.json", "target_vocabulary.txt")
    private val required = setOf("model.bin", "config.json", "src.spm.model", "tgt.spm.model")
    private val metadata = setOf("LICENSE", "LICENSE.txt", "NOTICE", "README.md", "tokenizer_config.json", "special_tokens_map.json", "vmap.txt")
    private val ct2 = object : LocalModuleAdapter {
        override val id = CT2_MARIAN
        override val kind = "translation"
        override fun validate(manifest: LocalModuleManifest) {
            require(manifest.id.startsWith("ct2-local-")) { "CT2 local module IDs must start with ct2-local-" }
            require(manifest.sources.isNotEmpty() && manifest.targets.size == 1) {
                "CT2 Marian mode 0 requires explicit source languages and exactly one target"
            }
            require(manifest.targets.intersect(manifest.sources).isEmpty()) { "Source and target must differ" }
            val names = manifest.files.map { it.name }.toSet()
            require(names.containsAll(required) && names.all { it in required || it in vocabulary || it in metadata }) {
                "Unsupported CT2 Marian file inventory"
            }
            require(names.any { it.startsWith("shared_vocabulary.") } ||
                names.any { it.startsWith("source_vocabulary.") } && names.any { it.startsWith("target_vocabulary.") }) {
                "CT2 requires a shared vocabulary or both source and target vocabularies"
            }
        }
    }
    data class GgufProfile(val family: String, val promptMode: String, val nativeMode: Int)
    // Only profiles whose tokenizer/chat envelope is implemented by Hearth's native runtime.
    val ggufProfiles = mapOf(
        "gguf-hy-mt-v1" to GgufProfile("hy-mt1.5", "default", 0),
        "gguf-hy-mt2-v1" to GgufProfile("hy-mt2", "default", 0),
        "gguf-translategemma-v1" to GgufProfile("translategemma", "default", 0),
        "gguf-eurollm-v1" to GgufProfile("eurollm", "euro", 2),
        "gguf-riva-v1" to GgufProfile("riva-translate", "riva", 3),
    )
    fun ggufProfile(adapter: String): GgufProfile? = ggufProfiles[adapter]
    private val ggufAdapters = ggufProfiles.map { (adapterId, profile) ->
        object : LocalModuleAdapter {
            override val id = adapterId
            override val kind = "translation"
            override fun validate(manifest: LocalModuleManifest) {
                require(manifest.id.startsWith("gguf-local-")) { "GGUF local IDs must start with gguf-local-" }
                require(manifest.files.size == 1 && manifest.files.single().name == "model.gguf") { "GGUF packages require model.gguf" }
                require(manifest.sources.isNotEmpty() && manifest.targets.isNotEmpty() &&
                    manifest.sources.any { a -> manifest.targets.any { b -> a != b } }) { "GGUF requires an explicit translation direction" }
                if (profile.family == "riva-translate") {
                    require(manifest.sources == setOf("en") || manifest.targets == setOf("en")) {
                        "Riva modules must declare English-paired directions"
                    }
                }
            }
        }
    }
    private val latin = object : LocalModuleAdapter {
        override val id = CT2_LATIN
        override val kind = "translation"
        override fun validate(manifest: LocalModuleManifest) {
            ct2.validate(manifest)
            require(manifest.sources == setOf("en") && manifest.targets == setOf("la"))
        }
    }
    private val adapters = (listOf(ct2, latin) + ggufAdapters).associateBy { it.id }
    fun validate(manifest: LocalModuleManifest) {
        val adapter = adapters[manifest.adapter] ?: error("Unsupported local module adapter: ${manifest.adapter}")
        require(adapter.kind == manifest.kind) { "Module kind does not match its adapter" }
        adapter.validate(manifest)
    }
}

object LocalModuleArchive {
    const val MANIFEST = "hearth-translation.json"
    // Match upstream model-integrity single-file and tree bounds; stream to available disk.
    const val MAX_FILE_BYTES = 8L * 1024 * 1024 * 1024
    const val MAX_BYTES = 16L * 1024 * 1024 * 1024
    private const val DISK_RESERVE = 64L * 1024 * 1024
    const val MAX_ENTRIES = 16
    const val MAX_MANIFEST_BYTES = 16384L
    private val idPattern = Regex("[a-z][a-z0-9_-]{2,79}")
    private val languagePattern = Regex("(?:[a-z]{2,8}(?:-[a-z0-9]{1,8}){0,6}|x(?:-[a-z0-9]{1,8}){1,6})")
    private val filePattern = Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,179}")
    private val shaPattern = Regex("[a-f0-9]{64}")
    private val keys = setOf("schemaVersion", "modelId", "label", "kind", "adapter", "sources", "targets", "files", "license", "origin")

    private fun fileSafe(name: String): Boolean =
        filePattern.matches(name) && !name.endsWith(".") && name != "." && name != ".." &&
            name.substringBefore('.').uppercase(Locale.ROOT) !in
                (setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") })

    fun readManifest(root: File): LocalModuleManifest {
        require(root.isDirectory && !Files.isSymbolicLink(root.toPath())) { "Invalid local module directory" }
        val file = File(root, MANIFEST)
        require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() in 1..MAX_MANIFEST_BYTES) {
            "Missing or oversized $MANIFEST"
        }
        return parse(file.readText(Charsets.UTF_8))
    }

    fun parse(raw: String): LocalModuleManifest {
        require(raw.toByteArray(Charsets.UTF_8).size.toLong() <= MAX_MANIFEST_BYTES) { "Oversized local module manifest" }
        val json = Json.parseToJsonElement(raw).jsonObject
        require(json.keys == keys && json.getValue("schemaVersion").jsonPrimitive.let { !it.isString && it.content == "2" }) {
            "Unsupported local module manifest schema"
        }
        fun text(key: String, max: Int): String = json.getValue(key).jsonPrimitive.let {
            require(it.isString && it.content.isNotBlank() && it.content.length <= max && it.content.none { ch -> Character.isISOControl(ch) }) {
                "Invalid local module field: $key"
            }
            it.content
        }
        fun langs(key: String): Set<String> {
            val values = json.getValue(key).jsonArray.map {
                require(it.jsonPrimitive.isString) { "Invalid language code" }
                it.jsonPrimitive.content
            }
            require(values.size <= 500 && values.toSet().size == values.size &&
                values.all { languagePattern.matches(it) && it !in setOf("und", "mul", "zxx", "auto", "model") }) { "Invalid module languages: $key" }
            return values.toSet()
        }
        val parts = json.getValue("files").jsonArray.map {
            val part = it.jsonObject
            require(part.keys == setOf("name", "bytes", "sha256")) { "Invalid module component fields" }
            val name = part.getValue("name").jsonPrimitive.let { value -> require(value.isString); value.content }
            val bytes = part.getValue("bytes").jsonPrimitive.let { value -> require(!value.isString); value.long }
            val hash = part.getValue("sha256").jsonPrimitive.let { value -> require(value.isString); value.content }
            require(fileSafe(name) && !name.equals(MANIFEST, true) && bytes in 1..MAX_FILE_BYTES && shaPattern.matches(hash)) {
                "Invalid module component: $name"
            }
            LocalModuleFile(name, bytes, hash)
        }
        require(parts.size in 1 until MAX_ENTRIES &&
            parts.map { it.name.lowercase(Locale.ROOT) }.toSet().size == parts.size &&
            parts.fold(raw.toByteArray(Charsets.UTF_8).size.toLong()) { total, part -> Math.addExact(total, part.bytes) } <= MAX_BYTES) {
            "Module exceeds file count or expanded size limit, or contains duplicate names"
        }
        val id = text("modelId", 80)
        require(idPattern.matches(id)) { "Invalid local module ID" }
        val origin = text("origin", 512)
        if (origin != "local") {
            val uri = java.net.URI(origin)
            require(uri.scheme == "https" && uri.host != null && uri.userInfo == null) { "Module origin must be local or an HTTPS reference (never fetched)" }
        }
        val manifest = LocalModuleManifest(id, text("label", 120), text("kind", 40), text("adapter", 80),
            langs("sources"), langs("targets"), parts, text("license", 160), origin)
        LocalModuleAdapters.validate(manifest)
        return manifest
    }

    fun checkInventory(root: File, manifest: LocalModuleManifest) {
        require(root.isDirectory && !Files.isSymbolicLink(root.toPath())) { "Invalid local module root" }
        val entries = root.listFiles() ?: error("Cannot read local module directory")
        require(entries.map { it.name }.toSet() == manifest.files.map { it.name }.toSet() + MANIFEST) {
            "Local module contains missing or extra components"
        }
        require(entries.all { it.isFile && !Files.isSymbolicLink(it.toPath()) }) { "Unsafe local module component" }
        for (part in manifest.files) require(File(root, part.name).length() == part.bytes) {
            "Missing or truncated module component: ${part.name}"
        }
        if (LocalModuleAdapters.ggufProfile(manifest.adapter) != null) {
            val header = ByteArray(8)
            java.io.DataInputStream(File(root, "model.gguf").inputStream()).use { it.readFully(header) }
            require(header.take(4).toByteArray().contentEquals("GGUF".toByteArray(Charsets.US_ASCII)) &&
                header[4].toInt() in 2..3 && header.sliceArray(5..7).all { it.toInt() == 0 }) { "Unsupported GGUF header/version" }
        }
    }

    /**
     * ZIP data is bounded and staged in a private directory. No executable files,
     * paths, network requests or activation. The caller atomically publishes the verified directory.
     */
    fun stage(parent: File, input: InputStream, checkActive: () -> Unit = {}): Pair<LocalModuleManifest, File> {
        require(parent.isDirectory && !Files.isSymbolicLink(parent.toPath())) { "Invalid module staging parent" }
        val budget = minOf(MAX_BYTES, (parent.usableSpace - DISK_RESERVE).coerceAtLeast(0))
        require(budget > 0) { "Not enough free space for a local module" }
        val work = Files.createTempDirectory(parent.toPath(), ".local-module-").toFile()
        try {
            var total = 0L
            val seen = mutableSetOf<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    checkActive()
                    val entry = zip.nextEntry ?: break
                    val name = entry.name
                    require(!entry.isDirectory && fileSafe(name) &&
                        seen.size < MAX_ENTRIES && seen.add(name.lowercase(Locale.ROOT))) { "Unsafe or duplicate module ZIP entry: $name" }
                    require(entry.size < 0 || entry.size <= if (name == MANIFEST) MAX_MANIFEST_BYTES else minOf(MAX_FILE_BYTES, budget)) {
                        "Oversized module ZIP entry"
                    }
                    var part = 0L
                    File(work, name).outputStream().buffered().use { out ->
                        val buffer = ByteArray(65536)
                        while (true) {
                            checkActive()
                            val n = zip.read(buffer)
                            if (n < 0) break
                            total = Math.addExact(total, n.toLong()); part = Math.addExact(part, n.toLong())
                            require(total <= budget && part <= MAX_FILE_BYTES && (name != MANIFEST || part <= MAX_MANIFEST_BYTES)) { "Module ZIP exceeds expansion limit" }
                            out.write(buffer, 0, n)
                        }
                    }
                    zip.closeEntry()
                }
            }
            val manifest = readManifest(work)
            manifest.verify(work, checkActive)
            return manifest to work
        } catch (error: Throwable) {
            work.deleteRecursively()
            throw error
        }
    }

    /** A new identity cannot overwrite an installed model; use a new ID for a new revision. */
    fun publish(parent: File, staged: File, manifest: LocalModuleManifest): File {
        require(staged.parentFile.canonicalFile == parent.canonicalFile) { "Module must be staged beside its destination" }
        val target = File(parent, manifest.id)
        require(!Files.exists(target.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)) { "Module ID already installed: ${manifest.id}" }
        Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
        return target
    }
}
