package com.sal7one.transiber.platform.android.resources

import android.content.Context
import android.net.Uri
import com.sal7one.hearth.core.registry.*
import com.sal7one.hearth.core.tasks.*
import java.io.File
import com.sal7one.hearth.core.resources.PinnedLanguageDatabaseInstaller
import java.io.PushbackInputStream
import java.util.zip.GZIPInputStream
import java.security.MessageDigest

/** User-imported dictionaries live in app-owned storage. The digest identifies bytes,
 * not publisher authenticity. No external SQLite database is opened in-place. */
internal class LexiconStore(private val context:Context) {
    private val root=File(context.filesDir,"language-lexicons")
    private val verifier=SetupModelVerifier()
    data class Installed(val file:File,val language:String,val source:LexiconSource,val morphology:Boolean=false,val spellingIndex:Boolean=false) {
        val id="lexicon-"+file.nameWithoutExtension
        fun descriptors()=(languageDataCapabilities(morphology)+if(morphology && spellingIndex)listOf(ModelCapability.SPELLING)else emptyList()).map{cap->
            ModelDescriptor(id,language+" · "+(if(morphology)"UniMorph" else source.glossLanguage)+" · "+source.revision.take(12),cap,setOf(language),if(morphology)"sqlite-morphology" else "sqlite-lexicon",setOf(id),
                provenance=ModelProvenance(source.source,source.license,source.revision,
                    installation=ModelInstallContract(if(morphology)"sqlite-morphology" else "sqlite-lexicon",files=listOf(ModelFileRequirement(file.name,file.length(),file.nameWithoutExtension)))))
        }
    }
    fun installed():List<Installed> = root.listFiles().orEmpty().filter{it.isFile && it.name.matches(Regex("[a-f0-9]{64}\\.sqlite"))}
        .sortedByDescending{it.lastModified()}.mapNotNull{file->
            runCatching{
                val inspection=verifier.inspect(file,file.nameWithoutExtension)
                require(inspection.sizeBytes==file.length())
                describe(file,false)
            }.getOrNull()
        }
    @Synchronized fun installPinned(source:java.io.InputStream,expected:com.sal7one.hearth.core.registry.LanguageResourceCatalog.Pack,
                                    checkActive:()->Unit):Installed=source.use{
        val installed=PinnedLanguageDatabaseInstaller.install(it,root.toPath(),expected,{AndroidLanguageDatabase(it.toFile())},checkActive=checkActive)
        describe(installed.toFile(),false)
    }
    @Synchronized fun install(uri:Uri,expected:com.sal7one.hearth.core.registry.LanguageResourceCatalog.Pack?=null,checkActive:()->Unit={}):Installed {
        if(expected!=null){
            val source=checkNotNull(context.contentResolver.openInputStream(uri)){"Cannot open language resource"}
            return installPinned(source,expected,checkActive)
        }
        check(root.isDirectory || root.mkdirs())
        val tmp=File.createTempFile("lexicon-",".partial",root)
        try{
            val digest=MessageDigest.getInstance("SHA-256")
            var total=0L
            requireNotNull(context.contentResolver.openInputStream(uri)){"Cannot open language resource"}.use{raw->
                val peek=PushbackInputStream(raw,2)
                val a=peek.read();val b=peek.read()
                if(b>=0)peek.unread(b);if(a>=0)peek.unread(a)
                val compressed=a==0x1f && b==0x8b
                val input=if(compressed)GZIPInputStream(peek,64*1024)else peek
                input.use{stream->tmp.outputStream().use{out->
                    val buf=ByteArray(64*1024)
                    while(true){checkActive();val n=stream.read(buf);if(n<0)break
                        total+=n;require(total<=1_073_741_824L){"Language resource exceeds its size limit"}
                        require(root.usableSpace>16L*1024*1024){"Insufficient storage"}
                        digest.update(buf,0,n);out.write(buf,0,n)
                    }
                }}
            }
            val hex=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            val target=File(root,"$hex.sqlite")
            val info=describe(tmp,true).copy(file=target)
            checkActive()
            if(target.exists()){
                val valid=runCatching{
                    com.sal7one.common_jni.model.ModelIntegrity.inspect(target,hex)
                    target.length()==total
                }.getOrDefault(false)
                if(!valid)java.nio.file.Files.move(tmp.toPath(),target.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING)
            }else check(tmp.renameTo(target)){"Language resource installation failed"}
            return info
        }finally{tmp.delete()}
    }
    @Synchronized fun remove(id:String):Boolean {
        val digest=id.removePrefix("lexicon-")
        require(id.startsWith("lexicon-") && digest.matches(Regex("[a-f0-9]{64}"))){"Unknown dictionary resource"}
        return java.nio.file.Files.deleteIfExists(File(root,"$digest.sqlite").toPath())
    }
    private fun describe(file:File,validate:Boolean):Installed {
        return com.sal7one.hearth.core.resources.LanguageDatabaseReader(AndroidLanguageDatabase(file)).use{reader->
            if(validate)reader.validate()
            Installed(file,reader.language,reader.source,reader.morphology,reader.hasSpelling)
        }
    }
    fun open(language:String,ids:List<String>):LexiconReader? {
        val models=installed().filter{it.id in ids && it.language==language}
        if(models.isEmpty())return null
        val readers=mutableListOf<LexiconReader>()
        try {
            for(m in models)readers+=if(m.morphology)SQLiteMorphology(m.file) else SQLiteLexicon(m.file)
            return CombinedLanguageReader(readers)
        }catch(e:Exception){readers.forEach{runCatching{it.close()}};throw e}
    }
}

