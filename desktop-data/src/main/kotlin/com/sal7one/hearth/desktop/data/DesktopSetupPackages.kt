package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.modules.StarterModels
import kotlinx.coroutines.*
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.ZipFile

/** Transport-only cards use the existing durable model queue. The ZIP hash is the trust
 * root, including for provider executables. They are not themselves inference engines.
 */
object DesktopSetupPackages {
    private val packages=StarterModels.parts.drop(1)+StarterModels.desktopProviders
    val ids get()=listOf(StarterModels.MULTILINGUAL,"whisper-base-q5_1")+packages.map {it.downloadId}
    fun catalog():List<DesktopModelCard> = packages.map {part->
        DesktopModelCard(part.downloadId,when(part.id){
            "tesseract"->"Tesseract · offline image recognition"
            "espeak-ng"->"eSpeak NG · offline read aloud"
            "ct2-local-opus-latin-en-int8"->"OPUS-MT · Latin → English"
            else->"OPUS-MT · English → Latin"
        },"setup-package",null,"setup-package",emptySet(),part.url,
            when(part.id){"espeak-ng"->"GPL-3.0";else->"Apache-2.0"},"Pinned installation package",emptyMap(),
            listOf(DesktopModelArtifact(part.name,part.url,part.bytes,part.sha256)),platforms=setOf("windows-x64"))
    }
    fun ready(library:DesktopModelLibrary,id:String):Boolean {
        val part=packages.firstOrNull {it.downloadId==id} ?: return library.installedSelection(id)!=null
        return if(part in StarterModels.desktopProviders) library.installedSelection(id)!=null &&
            Files.isRegularFile(library.directory.resolve("models").resolve(id).resolve("provider/hearth-plugin.json"))
        else library.installedSelection(part.id)!=null
    }
    private fun archive(directory:Path,part:StarterModels.Part)=directory.resolve("models").resolve(part.downloadId).resolve(part.name)
    private fun root(directory:Path,part:StarterModels.Part)=archive(directory,part).parent.resolve("provider")
    private fun manifest(zip:ZipFile):Pair<String,String>{
        val entries=zip.entries().asSequence().filter { !it.isDirectory && it.name.substringAfterLast('/')=="hearth-plugin.json" }.toList()
        require(entries.size==1)
        val item=entries.single()
        require(item.size in 1..8L*1024*1024)
        val raw=zip.getInputStream(item).use {it.readNBytes((8*1024*1024)+1)}
        require(raw.size.toLong()==item.size)
        return item.name.substringBeforeLast('/',"").let {if(it.isEmpty())"" else "$it/"} to raw.toString(Charsets.UTF_8)
    }
    private fun verifyArchive(path:Path,part:StarterModels.Part){
        require(Files.isRegularFile(path) && !Files.isSymbolicLink(path) && Files.size(path)==part.bytes){"Download ${part.name} in Models first"}
        val digest=MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use {input->
            val buffer=ByteArray(65536)
            while(true){val n=input.read(buffer);if(n<0)break;digest.update(buffer,0,n)}
        }
        require(digest.digest().joinToString(""){"%02x".format(it)}==part.sha256){"Package checksum mismatch: ${part.name}"}
    }
    fun provider(directory:Path,name:String):DesktopExtensionHost.Provider? {
        val part=StarterModels.desktopProviders.single {it.id==name}
        val destination=root(directory,part)
        if(!Files.isDirectory(destination))return null
        val zip=archive(directory,part)
        verifyArchive(zip,part)
        val expected=ZipFile(zip.toFile()).use {manifest(it).second}
        return DesktopExtensionHost.inspect(destination).also { require(it.manifest==expected){"Provider manifest changed"} }
    }
    suspend fun install(library:DesktopModelLibrary,id:String) = withContext(Dispatchers.IO) {
        val part=packages.firstOrNull {it.downloadId==id} ?: return@withContext
        val zip=Path.of(requireNotNull(library.installedSelection(id)).modelPath)
        verifyArchive(zip,part)
        if(part !in StarterModels.desktopProviders) {
            val existing=library.catalog.firstOrNull {it.id==part.id}
            if(existing!=null) library.verify(existing.id,library.directory.resolve("models").resolve(existing.id))
            else require(library.importLocalModule(zip).modelId==part.id)
            return@withContext
        }
        val destination=root(library.directory,part)
        if(Files.isDirectory(destination)) {
            try { requireNotNull(provider(library.directory,part.id));return@withContext }
            catch(e:CancellationException){throw e}
            catch(e:Exception){error("Installed provider is damaged. Remove the downloaded provider folder and retry: ${destination}")}
        }
        val work=Files.createTempDirectory(zip.parent,".provider-")
        try{
            val owner=currentCoroutineContext()
            ZipFile(zip.toFile()).use {z->
                val (prefix,raw)=manifest(z)
                var bytes=0L
                val seen=mutableSetOf<String>()
                for(entry in z.entries().asSequence()) {
                    owner.ensureActive()
                    if(entry.isDirectory)continue
                    require(entry.name.startsWith(prefix))
                    val relative=entry.name.removePrefix(prefix)
                    require(DesktopExtensionHost.validProviderPath(relative) && seen.add(relative.lowercase(java.util.Locale.ROOT))){"Unsafe provider ZIP path"}
                    require(entry.size>=0)
                    bytes=Math.addExact(bytes,entry.size)
                    require(bytes<=512L*1024*1024)
                    val target=work.resolve(relative).normalize()
                    require(target.startsWith(work))
                    Files.createDirectories(target.parent)
                    z.getInputStream(entry).use {input->Files.newOutputStream(target).use {output->
                        var total=0L;val buffer=ByteArray(65536)
                        while(true){owner.ensureActive();val n=input.read(buffer);if(n<0)break;total+=n;require(total<=entry.size);output.write(buffer,0,n)}
                        require(total==entry.size)
                    }}
                }
                val installed=DesktopExtensionHost.inspect(work)
                require(installed.manifest==raw)
                for(pin in installed.files){
                    owner.ensureActive()
                    require(DesktopModelLibrary.digest(work.resolve(pin.path))==pin.sha256){"Provider component checksum mismatch"}
                }
            }
            Files.move(work,destination,StandardCopyOption.ATOMIC_MOVE)
        } finally {work.toFile().deleteRecursively()}
    }
}
