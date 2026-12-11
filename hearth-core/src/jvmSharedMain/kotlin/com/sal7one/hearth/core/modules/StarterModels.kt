package com.sal7one.hearth.core.modules

import com.sal7one.hearth.core.OfflineTranslationRoutes
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Curated onboarding data, not a new inference or model format. Each inner ZIP is the existing
 * release asset, pinned independently. Installs are retryable and publish through existing stores.
 */
object StarterModels {
    const val RELEASE = "https://github.com/4morrbronwordrhin1970t-star/Hearth/releases/tag/offline-starter-5"
    const val DOWNLOAD = "https://github.com/4morrbronwordrhin1970t-star/Hearth/releases/download/offline-starter-5/Hearth-Starter-Models.zip"
    const val MULTILINGUAL = "ct2-small100-int8"
    const val ASSET_BASE = "https://github.com/4morrbronwordrhin1970t-star/Hearth/releases/download/offline-workspace-6/"
    data class Part(val id:String,val name:String,val bytes:Long,val sha256:String,
                    val source:String?=null,val target:String?=null,val family:String?=null) {
        init { require((source==null)==(target==null)); require(source==null || source!=target) }
        val route get() = source?.let { OfflineTranslationRoutes.Model(id,setOf(it),setOf(checkNotNull(target))) }

        val downloadId get() = "setup-$id"
        val url get() = ASSET_BASE + name
    }
    fun download(id: String) = parts.firstOrNull { it.downloadId == id }
    val desktopProviders = listOf(
        Part("tesseract","tesseract.zip",51387384L,"033406f85ea788e01e4b6920135c87974d3ebdace16295e44670c0ee3e011105"),
        Part("espeak-ng","espeak-ng.zip",41357240L,"1093f12774793cb4537b208fa5b093e42c3831380319633cc7b67e06b1ea329b"),
    )
    const val VOICE_APK_ID = "setup-espeak-android"
    const val VOICE_APK_URL = "https://f-droid.org/repo/com.reecedunn.espeak_22.apk"
    const val VOICE_APK_BYTES = 10446659L
    const val VOICE_APK_SHA256 = "0a7822fec54d7f7ae759ffedc9afeaa77f809587b171fb2101998787821ec790"
    val parts = listOf(
        Part(MULTILINGUAL,"small100-int8.zip",283117876L,"91febdecab641e8c6f5305659879bc776fdd4ff881bd53482db6da6bea0db021"),
        Part("ct2-local-opus-latin-en-int8","opus-latin-en.zip",64155807L,"235b8223a4d7d028f8a44524f24c9118ae31993a011dc557138290ae15cc6098","la","en","OPUS-MT"),
        Part("ct2-local-opus-en-latin-int8","opus-english-latin.zip",66141509L,"551c1e5446e7b5664b263f3e1947baa5f15d1e5d701afe4534d354abe8425364","en","la","OPUS-MT"),
    )
    suspend fun install(input:InputStream,cache:File,progress:(Int,String)->Unit,
                        installPart:suspend (Part,File)->Unit) {
        val owner=currentCoroutineContext()
        val work=java.nio.file.Files.createTempDirectory(cache.toPath(),"hearth-starter-").toFile()
        try {
            val seen=mutableSetOf<String>()
            ZipInputStream(input.buffered()).use { zip ->
                while(true) {
                    owner.ensureActive()
                    val entry=zip.nextEntry ?: break
                    val part=parts.singleOrNull {it.name==entry.name} ?: error("Not a Hearth starter model pack: ${entry.name}")
                    require(!entry.isDirectory && seen.add(part.name)){"Duplicate or invalid starter model"}
                    require(entry.size<0 || entry.size==part.bytes){"Incorrect model package size"}
                    progress(seen.size-1,part.name)
                    val file=File(work,part.name)
                    val digest=MessageDigest.getInstance("SHA-256")
                    var total=0L
                    try {
                        file.outputStream().buffered().use {out->
                            val buffer=ByteArray(65536)
                            while(true){
                                owner.ensureActive()
                                val n=zip.read(buffer)
                                if(n<0)break
                                total+=n
                                require(total<=part.bytes){"Model archive exceeds its pinned size"}
                                digest.update(buffer,0,n);out.write(buffer,0,n)
                            }
                        }
                        require(total==part.bytes && digest.digest().joinToString(""){"%02x".format(it)}==part.sha256){"Model download is incomplete or modified: ${part.name}"}
                        installPart(part,file)
                        progress(seen.size,part.name)
                    } finally {file.delete()}
                    zip.closeEntry()
                }
            }
            require(seen.size==parts.size){"Starter pack is incomplete. Download the complete ZIP."}
        } finally {work.deleteRecursively()}
    }
}
