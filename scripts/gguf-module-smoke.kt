package com.sal7one.hearth.core.modules

import com.sal7one.common_jni.translation.TranslationCatalog
import com.sal7one.common_jni.translation.TranslationLanguages
import com.sal7one.transiber.translation.LocalTranslationModels
import com.sal7one.hearth.desktop.data.DesktopModelLibrary
import kotlinx.coroutines.runBlocking
import java.io.File
import java.nio.file.Files

/** Fixture tests package import and dispatch metadata, NOT GGUF inference. */
fun main(args: Array<String>) = runBlocking {
    val zip = File(args.single())
    val root = Files.createTempDirectory("hearth-gguf-module-").toFile()
    try {
        val androidRoot = File(root, "android")
        val store = LocalTranslationModels(androidRoot)
        val (spec, file) = zip.inputStream().use { store.importModule(it) }
        check(spec.supports("la", "zh") && spec.supports("x-demo", "en"))
        check(!spec.supports("en", "la") && spec.promptMode == 0)
        check(TranslationLanguages.isExplicitCode("x-demo"))
        check(spec.prompt("Salve!", "la", "zh").contains("Salve!"))
        check(runCatching { spec.url }.isFailure)
        check(file == store.file(spec) && spec in store.installed())
        TranslationCatalog.restoreLocal(androidRoot) { error(it) }
        check(TranslationCatalog.find(spec.id) == spec)
        check(runCatching { zip.inputStream().use { store.importModule(it) } }.isFailure)
        println("PASS Android GGUF manifest/import/restore, custom language, prompt dispatch, no download, duplicate rejection")
        val desktopRoot = File(root, "desktop").toPath()
        val lib = DesktopModelLibrary(desktopRoot, emptyList())
        val sel = lib.importLocalModule(zip.toPath())
        check(sel.engineId == "llama-translation-local" && sel.options["promptMode"] == "default")
        check(sel.options["family"] == "translategemma" && sel.options["sha256"] == spec.sha256)
        check(File(sel.modelPath).isFile)
        val restarted = DesktopModelLibrary(desktopRoot, emptyList())
        restarted.refresh()
        check(restarted.installedSelection(spec.id) == sel)
        check(restarted.verify(spec.id, File(sel.modelPath).toPath()) == sel)
        File(sel.modelPath).appendText("tamper")
        restarted.refresh()
        check(restarted.installedSelection(spec.id) == null)
        println("PASS Desktop GGUF import, actual engine route, restart, tamper detection")
    } finally { root.deleteRecursively() }
}
