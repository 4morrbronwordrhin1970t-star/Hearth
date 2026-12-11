package com.sal7one.hearth.desktop.resources

import com.sal7one.hearth.desktop.*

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

    fun provider(name: String, directory:Path?=null): DesktopExtensionHost.Provider? {
        require(name in setOf("espeak-ng","tesseract"))
        if(directory!=null) com.sal7one.hearth.desktop.data.DesktopSetupPackages.provider(directory,name)?.let{return it}
        val bundled=root ?: return null
        val folder=bundled.resolve(name)
        if(!Files.isDirectory(folder))return null
        val result=DesktopExtensionHost.inspect(folder)
        val expected=Files.readString(bundled.resolve("$name.manifest.sha256")).trim()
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

    fun providers(directory:Path):List<OfflineProviderBinding<Path>> = listOfNotNull(provider("tesseract",directory),provider("espeak-ng",directory)).map { provider ->
        OfflineProviderBinding("bundled:${provider.descriptor.id}",provider.descriptor,true){ op,request ->
            DesktopExtensionHost.execute(provider,op,request.source,request.target,request.text,request.input)
        }
    }

    fun voice(directory:Path):com.sal7one.hearth.desktop.runtime.IncludedVoice? {
        if(!System.getProperty("os.name").lowercase(java.util.Locale.ROOT).contains("windows"))return null
        return com.sal7one.hearth.desktop.runtime.IncludedVoice(setOf("la","en","fr","zh","ko")){text,language->
            val provider=withContext(Dispatchers.IO){provider("espeak-ng",directory)} ?: error("Download eSpeak NG from Models → Recommended first")
            val op=provider.descriptor.operations.single {it.kind=="tts"}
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
