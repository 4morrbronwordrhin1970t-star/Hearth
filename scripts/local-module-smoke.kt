package com.sal7one.hearth.core.modules

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry

/** Host acceptance for actual pack staging, persistence and integrity (not model inference). */
fun main(args: Array<String>) {
    require(args.size == 1)
    val packageFile = File(args.single())
    val parent = Files.createTempDirectory("hearth-module-smoke-").toFile()
    try {
        val (manifest, staged) = packageFile.inputStream().use { LocalModuleArchive.stage(parent, it) }
        check("la" in manifest.sources && manifest.targets == setOf("en"))
        val installed = LocalModuleArchive.publish(parent, staged, manifest)
        check(!staged.exists() && installed.name == manifest.id)
        check(LocalModuleArchive.readManifest(installed) == manifest)
        manifest.verify(installed)
        println("PASS: import, publish, restore, Latin direction and file pins")
        val (same, duplicate) = packageFile.inputStream().use { LocalModuleArchive.stage(parent, it) }
        try {
            check(runCatching { LocalModuleArchive.publish(parent, duplicate, same) }.isFailure)
        } finally { duplicate.deleteRecursively() }
        println("PASS: duplicate module cannot overwrite installed files")
        File(installed, "model.bin").appendText("tamper")
        check(runCatching { manifest.verify(installed) }.isFailure)
        println("PASS: changed model rejected")
        val bad = File(parent, "invalid.zip")
        ZipOutputStream(bad.outputStream()).use { zip ->
            zip.putNextEntry(ZipEntry("../escape"))
            zip.write("bad".toByteArray())
            zip.closeEntry()
        }
        check(runCatching { bad.inputStream().use { LocalModuleArchive.stage(parent, it) } }.isFailure)
        check(!File(parent, "escape").exists())
        println("PASS: path traversal rejected")
    } finally { parent.deleteRecursively() }
}
