package com.sal7one.hearth.desktop.data

import com.sal7one.hearth.core.resources.*
import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import java.sql.Connection
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.ConcurrentHashMap
import com.sal7one.hearth.core.registry.LanguageResourceCatalog
import com.sal7one.hearth.core.tasks.LexiconReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class DesktopLanguageDatabase(file:Path):ReadOnlyLanguageDatabase {
    private val connection:Connection
    init{
        require(Files.isRegularFile(file) && !Files.isSymbolicLink(file)){"Invalid language database file"}
        Class.forName("org.sqlite.JDBC")
        connection=DriverManager.getConnection("jdbc:sqlite:"+file.toAbsolutePath().normalize().toUri().toASCIIString()+"?mode=ro")
        try{connection.createStatement().use{it.execute("PRAGMA query_only=ON");it.execute("PRAGMA trusted_schema=OFF")}}
        catch(e:Throwable){connection.close();throw e}
    }
    @Synchronized override fun query(sql:String,args:List<String>):List<List<String>> =
        connection.prepareStatement(sql).use{statement->
            args.forEachIndexed{i,value->statement.setString(i+1,value)}
            statement.executeQuery().use{rows->
                val columns=rows.metaData.columnCount
                buildList{while(rows.next()){
                    check(size<1024){"Language database query exceeded its row bound"}
                    add((1..columns).map{rows.getString(it).orEmpty()})
                }}
            }
        }
    @Synchronized override fun close(){connection.close()}
    companion object {
        private val runtime by lazy{runCatching{
            Class.forName("org.sqlite.JDBC")
            DriverManager.getConnection("jdbc:sqlite::memory:").use{db->db.createStatement().use{it.executeQuery("SELECT 1").use{r->r.next() && r.getInt(1)==1}}}
        }.getOrDefault(false)}
        fun available()=runtime
    }
}

/** Existing resource library supplies a verified selection. Recheck changed file
 * identities before reading; cache only a successful digest for the same file stamp. */
internal object DesktopLanguageReaders {
    private data class Proof(val bytes:Long,val modified:java.nio.file.attribute.FileTime,val key:Any?,val digest:String)
    private val proofs=ConcurrentHashMap<Path,Proof>()
    private fun stamp(path:Path,sha:String):Proof{
        require(!Files.isSymbolicLink(path) && Files.isRegularFile(path)){"Missing language database"}
        require(!Files.isSymbolicLink(path.parent)){"Unsafe language database directory"}
        val attr=Files.readAttributes(path,BasicFileAttributes::class.java)
        return Proof(attr.size(),attr.lastModifiedTime(),attr.fileKey(),sha)
    }
    suspend fun open(pack:LanguageResourceCatalog.Pack,root:Path):LanguageDatabaseReader=withContext(Dispatchers.IO){
        val path=root.toAbsolutePath().normalize().resolve(pack.installedSha256+".sqlite")
        val before=stamp(path,pack.installedSha256)
        require(before.bytes==pack.installedBytes){"Language database size changed"}
        if(proofs[path]!=before){
            require(DesktopModelLibrary.digest(path)==pack.installedSha256){"Language database checksum changed"}
            require(stamp(path,pack.installedSha256)==before){"Language database changed during verification"}
            if(proofs.size>=256)proofs.clear()
            proofs[path]=before
        }
        val reader=LanguageDatabaseReader(DesktopLanguageDatabase(path))
        try{
            require(reader.language==pack.language && reader.morphology==pack.morphology &&
                reader.source.source==pack.source && reader.source.revision==pack.revision &&
                reader.source.license==pack.license && reader.source.glossLanguage==pack.glossLanguage){"Language database metadata changed"}
            reader
        }catch(e:Throwable){reader.close();throw e}
    }
}


/** Shared pinned data packages are registered in the existing desktop model library. */
internal fun desktopLanguageCards()=LanguageResourceCatalog.packs.map{pack->
    val adapter=if(pack.morphology)"sqlite-morphology" else "sqlite-lexicon"
    DesktopModelCard(pack.id,pack.label,"language-data",null,adapter,setOf(pack.language),pack.source,pack.license,
        "Pinned language data · "+pack.revision,emptyMap(),
        listOf(DesktopModelArtifact(pack.filename,pack.url,pack.bytes,pack.sha256)),
        archive=DesktopModelArchive("gzip","",pack.installedBytes,
            listOf(DesktopModelArchiveFile(pack.installedSha256+".sqlite",pack.installedBytes,pack.installedSha256))))
}

internal fun desktopSyntaxCards()=com.sal7one.hearth.core.registry.SyntaxResourceCatalog.packs.map{pack->
    DesktopModelCard(pack.id,"UDPipe · "+pack.treebank,"language-syntax",null,"udpipe-1.4",
        setOf(pack.language),pack.url,pack.license,"Pinned syntax model · "+pack.revision,emptyMap(),
        listOf(DesktopModelArtifact(pack.sha256+".udpipe",pack.url,pack.bytes,pack.sha256)))
}

internal fun desktopUnderstandingCards()=with(com.sal7one.hearth.core.registry.UnderstandingResource){
    listOf(DesktopModelCard(id,label,family,null,adapter,languages,modelCard,license,
        "Pinned instruction model for language understanding only",emptyMap(),
        listOf(DesktopModelArtifact(id+".gguf",url,bytes,sha256))))
}
