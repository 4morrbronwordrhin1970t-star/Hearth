package com.sal7one.hearth.core.modules

import com.sal7one.common_jni.translation.Ct2Archive
import com.sal7one.common_jni.translation.Ct2Catalog
import com.sal7one.common_jni.translation.TranslationLanguages
import com.sal7one.hearth.desktop.data.DesktopModelLibrary
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

fun main(args: Array<String>) = runBlocking {
    val zip = File(args.single())
    val root = Files.createTempDirectory("hearth-platform-module-").toFile()
    try {
        val androidParent = File(root, "android").apply { mkdir() }
        val work = File(androidParent, ".import").apply { mkdir() }
        val (spec, staged) = zip.inputStream().use { Ct2Archive.stage(work, it, allowLocal = true) }
        check(spec.supports("la", "en"))
        check(!spec.supports("en", "la"))
        check(!spec.downloadEnabled)
        val installed = File(androidParent, spec.id)
        Files.move(staged.toPath(), installed.toPath())
        Ct2Catalog.registerLocal(spec)
        check(Ct2Catalog.find(spec.id)?.supports("la", "en") == true)
        Ct2Catalog.restoreLocal(androidParent) { error(it) }
        check(Ct2Catalog.find(spec.id)?.supports("la", "en") == true)
        check(TranslationLanguages.label("la") == "Latin")
        spec.verify(installed)
        println("PASS Android shared CT2 import and restarted catalog: ${spec.id}")
        val desktopRoot = File(root, "desktop").toPath()
        val library = DesktopModelLibrary(desktopRoot, emptyList())
        val selection = library.importLocalModule(zip.toPath())
        check(selection.engineId == "marian-local" && selection.modelId == spec.id)
        check(selection.options["sources"]?.split(',')?.contains("la") == true)
        check(selection.options["targets"] == "en")
        check(library.installedSelection(spec.id) == selection)
        val restarted = DesktopModelLibrary(desktopRoot, emptyList())
        restarted.refresh()
        check(restarted.installedSelection(spec.id) == selection)
        check(runCatching { restarted.importLocalModule(zip.toPath()) }.isFailure)
        println("PASS Desktop production model library import, selection, restart, duplicate rejection")
    } finally { root.deleteRecursively() }
}
