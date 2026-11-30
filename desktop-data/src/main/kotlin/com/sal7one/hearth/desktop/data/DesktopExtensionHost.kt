package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.modules.OfflineExtensionProtocol as Protocol
import com.sal7one.hearth.core.modules.OfflineTaskOutput
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.FileVisitResult
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit

/** User-selected code plug-ins, not model-data ZIPs. No discovery or automatic execution.
 * A desktop provider runs with the logged-in user's permissions; it is not an OS sandbox.
 */
object DesktopExtensionHost {
    private const val MANIFEST = "hearth-plugin.json"
    private const val MAX_FILES = 100_000
    private const val MAX_TREE_BYTES = 16L * 1024 * 1024 * 1024
    // Real engines contain resource names such as voices/!v. Accept valid Windows
    // filename components, not just ASCII identifiers; reject aliases and traversal.
    private fun safePart(part: String): Boolean = part.length in 1..180 && part !in setOf(".", "..") &&
        !part.endsWith('.') && !part.endsWith(' ') && part.none { Character.isISOControl(it) || it in "<>:\"/\\|?*" }
    private val shaPattern = Regex("[a-f0-9]{64}")
    data class Pin(val path: String, val bytes: Long, val sha256: String)
    data class Provider(val root: Path, val descriptor: Protocol.Descriptor, val entrypoint: String, val files: List<Pin>, val manifest: String)
    data class Output(override val text: String, val file: Path?, val work: Path) : OfflineTaskOutput {
        override val artifact get() = file?.toFile()
        override fun close() { deleteWork(work) }
    }

    private fun deleteWork(work: Path) {
        if (!Files.exists(work, LinkOption.NOFOLLOW_LINKS)) return
        // Do not follow a provider-created link or junction when cleaning output.
        val base = work.toAbsolutePath().normalize()
        Files.walkFileTree(work, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (!dir.toRealPath().startsWith(base)) {
                    Files.deleteIfExists(dir)
                    return FileVisitResult.SKIP_SUBTREE
                }
                return FileVisitResult.CONTINUE
            }
            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.deleteIfExists(file); return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(dir: Path, exc: java.io.IOException?): FileVisitResult {
                if (exc != null) throw exc
                Files.deleteIfExists(dir); return FileVisitResult.CONTINUE
            }
        })
    }
    internal fun validProviderPath(name: String): Boolean {
        val parts = name.split('/')
        return name.length <= 1000 && parts.size in 1..24 && parts.all { part ->
            safePart(part) && part.substringBefore('.').uppercase(Locale.ROOT) !in
                (setOf("CON", "PRN", "AUX", "NUL") + (1..9).flatMap { listOf("COM$it", "LPT$it") })
        }
    }
    private fun safePath(root: Path, name: String): Path {
        val parts = name.split('/')
        require(validProviderPath(name)) { "Unsafe provider path: $name" }
        val result = root.resolve(name).normalize()
        require(result.startsWith(root) && result != root)
        var p = root
        parts.forEach { part ->
            p = p.resolve(part)
            require(!Files.isSymbolicLink(p)) { "Provider cannot contain symbolic links" }
        }
        require(Files.isRegularFile(result, LinkOption.NOFOLLOW_LINKS) && result.toRealPath().startsWith(root)) { "Missing or unsafe provider file: $name" }
        return result
    }
    private fun readSmall(path: Path, max: Long): String {
        require(Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS) && Files.size(path) in 1..max)
        return Files.newInputStream(path).use { stream ->
            val bytes = stream.readNBytes((max + 1).toInt())
            require(bytes.size.toLong() <= max)
            bytes.toString(Charsets.UTF_8)
        }
    }
    fun inspect(directory: Path): Provider {
        require(!Files.isSymbolicLink(directory))
        val root = directory.toRealPath()
        require(Files.isDirectory(root))
        val raw = readSmall(safePath(root, MANIFEST), 8L * 1024 * 1024)
        val obj = Json.parseToJsonElement(raw).jsonObject
        require(obj.keys == setOf("descriptor", "entrypoint", "files"))
        val desc = Protocol.parseDescriptor(obj.getValue("descriptor").toString())
        val entry = obj.getValue("entrypoint").jsonPrimitive.content
        require(entry.lowercase(Locale.ROOT).endsWith(".exe")) { "Windows providers must use an explicitly pinned .exe entrypoint" }
        val files = obj.getValue("files").jsonArray.map { e ->
            val item = e.jsonObject
            require(item.keys == setOf("path", "bytes", "sha256"))
            val name = item.getValue("path").jsonPrimitive.content
            val bytes = item.getValue("bytes").jsonPrimitive.long
            val hash = item.getValue("sha256").jsonPrimitive.content
            require(name.lowercase(Locale.ROOT) != MANIFEST && bytes in 0..MAX_TREE_BYTES && shaPattern.matches(hash))
            val path = safePath(root, name)
            require(Files.size(path) == bytes) { "Provider component has wrong size: $name" }
            Pin(name, bytes, hash)
        }
        require(files.size in 1..MAX_FILES && files.map { it.path.lowercase(Locale.ROOT) }.distinct().size == files.size)
        require(files.fold(0L) { total, pin -> Math.addExact(total, pin.bytes) } <= MAX_TREE_BYTES)
        require(files.any { it.path == entry && it.bytes > 0 })
        val inventory = mutableSetOf<String>()
        Files.walk(root).use { walk -> walk.forEach { path ->
            require(!Files.isSymbolicLink(path) && path.toRealPath().startsWith(root)) { "Unsafe provider directory entry" }
            if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                inventory += root.relativize(path).toString().replace(File.separatorChar, '/')
                require(inventory.size <= MAX_FILES + 1)
            } else require(Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
        } }
        require(inventory == files.map { it.path }.toSet() + MANIFEST) { "Provider contains unpinned or missing files" }
        return Provider(root, desc, entry, files, raw)
    }
    private suspend fun verify(provider: Provider) {
        val owner = currentCoroutineContext()
        require(inspect(provider.root) == provider) { "Provider manifest or inventory changed; choose it again" }
        for (pin in provider.files) {
            owner.ensureActive()
            val path = safePath(provider.root, pin.path)
            val hash = MessageDigest.getInstance("SHA-256")
            var total = 0L
            Files.newInputStream(path).buffered().use { input ->
                val buffer = ByteArray(65536)
                while (true) {
                    owner.ensureActive()
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    require(total <= pin.bytes)
                    hash.update(buffer, 0, n)
                }
            }
            require(total == pin.bytes && hash.digest().joinToString("") { "%02x".format(it) } == pin.sha256) {
                "Provider checksum failed: ${pin.path}"
            }
        }
    }
    suspend fun execute(provider: Provider, operation: Protocol.Operation, source: String, target: String,
                        text: String, input: Path?): Output = withContext(Dispatchers.IO) {
        require(operation in provider.descriptor.operations)
        val request = Protocol.request(operation, source, target, text)
        require((input != null) == (operation.input == "file"))
        verify(provider)
        val owner = currentCoroutineContext()
        // Windows java.io.tmpdir can use an 8.3 alias; retain the canonical root.
        val work = Files.createTempDirectory("hearth-extension-").toRealPath()
        var process: Process? = null
        try {
            val req = work.resolve("request.json")
            val response = work.resolve("response.json")
            val inputCopy = work.resolve("input.bin")
            val output = work.resolve(operation.outputName)
            require(output !in listOf(req, response, inputCopy)) { "Output filename is reserved" }
            Files.writeString(req, request, Charsets.UTF_8)
            if (input != null) {
                require(Files.isRegularFile(input) && Files.size(input) <= Protocol.MAX_FILE_BYTES)
                Files.newInputStream(input).use { src -> Files.newOutputStream(inputCopy).use { dst ->
                    val buffer = ByteArray(65536); var total = 0L
                    while (true) {
                        owner.ensureActive()
                        val n = src.read(buffer); if (n < 0) break
                        total += n; require(total <= Protocol.MAX_FILE_BYTES) { "Input file exceeds size limit" }
                        dst.write(buffer, 0, n)
                    }
                } }
            }
            val cmd = listOf(safePath(provider.root, provider.entrypoint).toString(),
                "--request", req.toString(), "--response", response.toString(),
                "--input", if (input == null) "" else inputCopy.toString(),
                "--output", if (operation.output == "file") output.toString() else "")
            val pb = ProcessBuilder(cmd).directory(provider.root.toFile())
                .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD)
            val env = pb.environment()
            val system = listOf("SystemRoot", "WINDIR", "LANG", "LC_ALL").mapNotNull { name -> env[name]?.let { name to it } }.toMap()
            env.clear()
            env.putAll(system)
            env["PATH"] = if (system["SystemRoot"] != null) provider.root.toString() + ";" + system["SystemRoot"] + "\\System32" else "/usr/bin:/bin"
            env["TEMP"] = work.toString(); env["TMP"] = work.toString()
            val running = pb.start(); process = running
            running.outputStream.close()
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Protocol.TIMEOUT_MS)
            while (!running.waitFor(200, TimeUnit.MILLISECONDS)) {
                owner.ensureActive()
                require(System.nanoTime() < deadline) { "Provider timed out" }
            }
            check(running.exitValue() == 0) { "Provider exited with code ${running.exitValue()}" }
            val result = Protocol.parseResult(operation, readSmall(response, Protocol.MAX_MESSAGE_BYTES.toLong()))
            val file = if (result.file) {
                require(Files.isRegularFile(output, LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(output) &&
                    Files.size(output) in 1..Protocol.MAX_FILE_BYTES && output.toRealPath().startsWith(work.toRealPath())) { "Provider output file is invalid" }
                output
            } else null
            Output(result.text, file, work)
        } catch (error: Throwable) {
            process?.let { p -> p.descendants().forEach { it.destroyForcibly() }; p.destroyForcibly() }
            try { deleteWork(work) } catch (cleanup: Throwable) { error.addSuppressed(cleanup) }
            throw error
        }
    }
}
