package com.sal7one.hearth.core.modules

import com.sal7one.hearth.desktop.data.DesktopExtensionHost
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

/** Runs an actual isolated local provider process, not a mock host. Linux fixture uses Python. */
fun main(args: Array<String>) = runBlocking {
    val root = Path.of(args.single()).toRealPath()
    val provider = DesktopExtensionHost.inspect(root)
    val p = provider.descriptor
    check(p.operations.map { it.kind }.toSet() == setOf("translation", "inspection", "file-write"))
    val text = p.operations.single { it.id == "latin-glossary" }
    val read = p.operations.single { it.id == "inspect-file" }
    val write = p.operations.single { it.id == "save-text" }
    check(runCatching { OfflineExtensionProtocol.request(text, "fr", "en", "salve") }.isFailure)
    DesktopExtensionHost.execute(provider, text, "la", "en", "salve", null).use {
        check(it.text == "hello" && it.file == null)
    }
    DesktopExtensionHost.execute(provider, write, "", "", "Salve, amice!", null).use { out ->
        val file = requireNotNull(out.file)
        check(Files.readString(file) == "Salve, amice!")
        DesktopExtensionHost.execute(provider, read, "", "", "", file).use {
            check(it.text == "13 bytes" && it.file == null)
        }
    }
    println("PASS real provider process: declared custom task kinds, Latin glossary, text output, file output, file input")
    val extra = root.resolve("unexpected.dll")
    Files.writeString(extra,"fixture only")
    try { check(runCatching { DesktopExtensionHost.inspect(root) }.isFailure) } finally { Files.delete(extra) }
    val entry = root.resolve(provider.entrypoint)
    val original = Files.readAllBytes(entry)
    val changed = original.copyOf().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
    Files.write(entry, changed)
    try { check(runCatching { DesktopExtensionHost.execute(provider,text,"la","en","salve",null) }.isFailure) }
    finally { Files.write(entry,original) }
    println("PASS unpinned file and same-length executable tampering rejected before execution")
}
