package com.sal7one.hearth.desktop

import com.sal7one.hearth.core.*
import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.desktop.data.DesktopExtensionHost
import com.sal7one.hearth.desktop.data.DesktopModelLibrary
import com.sal7one.hearth.desktop.data.DesktopSettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Only installer-owned resources are trusted here. Imported external providers still require consent. */
internal object DesktopBundledModels {
    private val root: Path? get() = System.getProperty("compose.application.resources.dir")
        ?.let { Path.of(it).resolve("hearth-bundled") }?.takeIf { Files.isDirectory(it) }

    fun starter(): Path? = root?.resolve("starter.zip")?.takeIf {Files.isRegularFile(it)}

    fun provider(name: String): DesktopExtensionHost.Provider? {
        require(name in setOf("espeak-ng","tesseract"))
        val directory=root ?: return null
        val folder=directory.resolve(name)
        if(!Files.isDirectory(folder))return null
        val result=DesktopExtensionHost.inspect(folder)
        val expected=Files.readString(directory.resolve("$name.manifest.sha256")).trim()
        val actual=MessageDigest.getInstance("SHA-256").digest(result.manifest.toByteArray(Charsets.UTF_8))
            .joinToString(""){"%02x".format(it)}
        check(actual==expected){"Included provider manifest changed: $name"}
        return result
    }

    suspend fun prepare(library:DesktopModelLibrary,store:DesktopSettingsStore) {
        val directory=root ?: return
        if(store.ui.value["bundled-models"]=="1")return
        val translation=library.importStarterModels(directory.resolve("starter.zip")){_,_->}
        val speech=library.importBundledSpeech(directory.resolve("ggml-base-q5_1.bin"))
        val config=store.config.value
        val chinese=java.util.Locale.getDefault().language=="zh"
        store.save(config.copy(translation=config.translation ?: translation,speech=config.speech ?: speech,
            sourceLanguage=if(config.translation==null)"en" else config.sourceLanguage,
            targetLanguage=if(config.translation==null) (if(chinese)"zh" else "fr") else config.targetLanguage))
        store.saveUi(mapOf("bundled-models" to "1"))
    }

    fun providers():List<OfflineProviderBinding<Path>> = listOfNotNull(provider("tesseract"),provider("espeak-ng")).map { provider ->
        OfflineProviderBinding("bundled:${provider.descriptor.id}",provider.descriptor,true){ op,request ->
            DesktopExtensionHost.execute(provider,op,request.source,request.target,request.text,request.input)
        }
    }

    fun voice():com.sal7one.hearth.desktop.runtime.IncludedVoice? {
        val provider=provider("espeak-ng") ?: return null
        val op=provider.descriptor.operations.single {it.kind=="tts"}
        return com.sal7one.hearth.desktop.runtime.IncludedVoice(op.targets.toSet()){text,language->
            val output=DesktopExtensionHost.execute(provider,op,"",language,text,null)
            output.use {
                val dest=Files.createTempFile("hearth-voice-",".wav")
                try { Files.copy(requireNotNull(output.file),dest,StandardCopyOption.REPLACE_EXISTING)
                    GeneratedAudio(dest.toString(),"audio/wav",text)
                }catch(e:Throwable){Files.deleteIfExists(dest);throw e}
            }
        }
    }
}
