package com.sal7one.transiber.platform.android.resources

import android.database.sqlite.SQLiteDatabase
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.text.Normalizer
import java.util.Locale

internal fun readLanguageDatabaseMetadata(file:File):Map<String,String> =
    SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY).use{db->
        require(db.version==1)
        db.rawQuery("SELECT key,value FROM metadata",null).use{c->buildMap{while(c.moveToNext())put(c.getString(0),c.getString(1))}}
            .also{m->require(m["schema"]=="1" && m["format"] in setOf("hearth.lexicon","hearth.morphology"))
                require(m["language"]?.matches(Regex("[a-zA-Z0-9-]{2,32}"))==true)
                require(listOf("source","revision","license","gloss_language").all{!m[it].isNullOrBlank()})
            }
    }

/** Standalone morphology package, with provenance independent from the dictionary. */
internal class SQLiteMorphology(file:File):LexiconReader {
    private val meta=readLanguageDatabaseMetadata(file).also{require(it["format"]=="hearth.morphology")}
    val language=meta.getValue("language")
    val source=LexiconSource(meta.getValue("source"),meta.getValue("revision"),meta.getValue("license"),meta.getValue("gloss_language"))
    private val db=SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY)
    override suspend fun lookup(language:String,word:String)=emptyList<LexicalHit>()
    override suspend fun hasWord(language:String,word:String)=false
    private val hasSpelling=db.rawQuery("SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('spelling','deletion')",null).use{it.moveToFirst() && it.getInt(0)==2}
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate> = withContext(Dispatchers.IO){
        if(language!=this@SQLiteMorphology.language || !hasSpelling)return@withContext emptyList()
        val normalized=Normalizer.normalize(word.trim(),Normalizer.Form.NFC).lowercase(Locale.ROOT).replace('’','\'')
        if(normalized.length !in 2..40)return@withContext emptyList()
        val points=normalized.codePoints().toArray()
        val keys=(listOf(normalized)+points.indices.map{i->String(points.filterIndexed{j,_->i!=j}.toIntArray(),0,points.size-1)}).distinct()
        val placeholders=keys.joinToString(","){"?"}
        db.rawQuery("SELECT DISTINCT s.normalized,s.frequency FROM deletion d JOIN spelling s ON s.normalized=d.word WHERE d.signature IN ($placeholders) ORDER BY s.frequency DESC,s.normalized LIMIT 1000",keys.toTypedArray()).use{c->
            buildList{while(c.moveToNext())add(SpellingCandidate(c.getString(0),c.getLong(1)))}
        }
    }
    override suspend fun analyze(language:String,word:String):List<MorphologyHit> = withContext(Dispatchers.IO){
        if(language!=this@SQLiteMorphology.language)return@withContext emptyList()
        val key=Normalizer.normalize(word.trim(),Normalizer.Form.NFC).lowercase(Locale.ROOT).replace('’','\'')
        db.rawQuery("SELECT lemma,features FROM morphology WHERE surface=? LIMIT 80",arrayOf(key)).use{c->
            buildList{while(c.moveToNext()){
                val a=JSONArray(c.getString(1))
                add(MorphologyHit(word,c.getString(0),(0 until a.length()).map{a.getString(it)},source))
            }}
        }
    }
    fun validate(){
        db.rawQuery("PRAGMA quick_check(1)",null).use{require(it.moveToFirst() && it.getString(0)=="ok")}
        db.rawQuery("SELECT surface,lemma,features FROM morphology LIMIT 1",null).use{require(it.moveToFirst())}
    }
    override fun close(){db.close()}
}
internal class CombinedLanguageReader(private val readers:List<LexiconReader>):LexiconReader {
    override suspend fun lookup(language:String,word:String)=readers.flatMap{it.lookup(language,word)}
        .distinctBy{it.entry.id to it.entry.source}
    override suspend fun candidates(language:String,word:String)=readers.flatMap{it.candidates(language,word)}
        .groupBy{it.word}.values.map{items->items.maxBy{it.frequency}}
    override suspend fun analyze(language:String,word:String)=readers.flatMap{it.analyze(language,word)}.distinct()
    override suspend fun hasWord(language:String,word:String)=readers.any{it.hasWord(language,word)}
    override fun close(){readers.forEach{runCatching{it.close()}}}
}

