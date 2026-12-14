package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

/** Common pinned SQLite installation lane. The platform supplies only its read-only transport. */
object PinnedLanguageDatabaseInstaller {
    private fun hex(hash:MessageDigest)=hash.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun copyChecked(input:InputStream,output:Path,bytes:Long,sha256:String,
        progress:(Long)->Unit,checkActive:()->Unit){
        val digest=MessageDigest.getInstance("SHA-256")
        var total=0L
        Files.newOutputStream(output).use{out->
            val buffer=ByteArray(65536)
            while(true){
                checkActive()
                val n=input.read(buffer)
                if(n<0)break
                total+=n
                require(total<=bytes){"Resource exceeds pinned size"}
                require(output.parent.toFile().usableSpace>16L*1024*1024){"Insufficient storage"}
                digest.update(buffer,0,n);out.write(buffer,0,n);progress(total)
            }
        }
        require(total==bytes && hex(digest)==sha256){"Resource size or SHA-256 mismatch"}
    }
    private class ArchiveInput(private val source:InputStream,private val limit:Long):InputStream(){
        private val digest=MessageDigest.getInstance("SHA-256")
        var count=0L;private set
        private fun advance(n:Int){count+=n;require(count<=limit){"Archive exceeds pinned size"}}
        override fun read():Int=source.read().also{if(it>=0){advance(1);digest.update(it.toByte())}}
        override fun read(b:ByteArray,off:Int,len:Int):Int=source.read(b,off,len).also{if(it>0){advance(it);digest.update(b,off,it)}}
        override fun available()=source.available()
        override fun close()=source.close()
        fun verify(bytes:Long,sha256:String){require(count==bytes && hex(digest)==sha256){"Archive SHA-256 mismatch"}}
    }
    fun install(input:InputStream,root:Path,pack:LanguageResourceCatalog.Pack,
        open:(Path)->ReadOnlyLanguageDatabase,progress:(Long)->Unit={},checkActive:()->Unit={}):Path{
        Files.createDirectories(root)
        require(!Files.isSymbolicLink(root))
        val target=root.resolve(pack.installedSha256+".sqlite")
        require(pack.installedSha256.matches(Regex("[a-f0-9]{64}")) && !Files.isSymbolicLink(target))
        val stage=Files.createTempFile(root,".language-",".sqlite")
        try{
            ArchiveInput(input,pack.bytes).use{archive->
                GZIPInputStream(archive,65536).use{decoded->
                    copyChecked(decoded,stage,pack.installedBytes,pack.installedSha256,progress,checkActive)
                    val tail=ByteArray(8192)
                    while(true){checkActive();if(archive.read(tail)<0)break}
                    archive.verify(pack.bytes,pack.sha256)
                }
            }
            LanguageDatabaseReader(open(stage)).use{reader->
                require(reader.language==pack.language && reader.morphology==pack.morphology &&
                    reader.source.source==pack.source && reader.source.revision==pack.revision &&
                    reader.source.license==pack.license && reader.source.glossLanguage==pack.glossLanguage &&
                    (!pack.hasSpellingIndex || reader.hasSpelling))
                reader.validate()
            }
            checkActive()
            try{Files.move(stage,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
            catch(_:java.nio.file.AtomicMoveNotSupportedException){Files.move(stage,target,StandardCopyOption.REPLACE_EXISTING)}
            return target
        }finally{Files.deleteIfExists(stage)}
    }
}
