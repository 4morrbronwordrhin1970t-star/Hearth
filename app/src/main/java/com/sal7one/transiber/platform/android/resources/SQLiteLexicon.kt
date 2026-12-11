package com.sal7one.transiber.platform.android.resources

import android.database.sqlite.SQLiteDatabase
import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Locale

/** A verified, installed single-language lexicon is opened read-only. */
internal class SQLiteLexicon(file:File):LexiconReader {
    private val db=SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY)
    private val metadata=try {
        require(db.version==1)
        db.rawQuery("SELECT key,value FROM metadata",null).use{c->
            buildMap{while(c.moveToNext())put(c.getString(0),c.getString(1))}
        }.also{m->
            require(m["format"]=="hearth.lexicon" && m["schema"]=="1")
            require(m["language"]?.matches(Regex("[a-zA-Z0-9-]{2,32}"))==true)
            require(listOf("source","revision","license","gloss_language").all{!m[it].isNullOrBlank()})
        }
    }catch(e:Exception){db.close();throw e}
    val language=metadata.getValue("language").also{require(it.matches(Regex("[a-zA-Z0-9-]{2,32}")))}
    val source=LexiconSource(metadata.getValue("source"),metadata.getValue("revision"),
        metadata.getValue("license"),metadata.getValue("gloss_language"))
    private fun norm(value:String)=Normalizer.normalize(value.trim(),Normalizer.Form.NFC).lowercase(Locale.ROOT).replace('’','\'')
    private fun JSONObject.objects(key:String):List<JSONObject> = optJSONArray(key)?.let{a->(0 until a.length()).mapNotNull{a.optJSONObject(it)}}.orEmpty()
    private fun JSONObject.strings(key:String):List<String> = optJSONArray(key)?.let{a->(0 until a.length()).mapNotNull{a.optString(it).takeIf(String::isNotBlank)}}.orEmpty()
    private fun JSONObject.words(key:String)=objects(key).mapNotNull{it.optString("word").takeIf(String::isNotBlank)}
    private fun entry(c:android.database.Cursor):LexicalEntry {
        val payload=c.getString(3)
        val json=JSONObject(payload)
        val senses=json.objects("senses").map{s->
            val glosses=s.strings("glosses")
            // Only associate entry-level translations where their sense labels match uniquely.
            val linked=json.objects("translations").filter{tr->
                val label=tr.optString("sense")
                label.isNotBlank() && label in glosses && json.objects("senses").count{label in it.strings("glosses")}==1
            }
            val translations=(s.objects("translations")+linked).mapNotNull{tr->
                val code=tr.optString("lang_code",tr.optString("code"));val text=tr.optString("word")
                if(code.isBlank() || text.isBlank())null else LexicalTranslation(code,text)
            }.distinct()
            LexicalSense(glosses,(s.strings("tags")+s.strings("raw_tags")).distinct(),translations,s.objects("examples").mapNotNull{ex->
                ex.optString("text").takeIf(String::isNotBlank)?.let{LexicalExample(it,ex.optString("translation",ex.optString("english")).takeIf(String::isNotBlank))}
            },s.words("synonyms"),s.words("antonyms"),s.words("form_of"))
        }
        return LexicalEntry(c.getString(0),c.getString(1),language,c.getString(2),payload,source,senses,
            json.objects("sounds").mapNotNull{sound->sound.optString("ipa").takeIf(String::isNotBlank) ?: sound.optString("pinyin").takeIf(String::isNotBlank)?.let{"Pinyin: $it"}}.distinct())
    }
    override suspend fun hasWord(language:String,word:String):Boolean=withContext(Dispatchers.IO){
        if(language!=this@SQLiteLexicon.language)return@withContext false
        db.rawQuery("SELECT 1 FROM entry WHERE language=? AND normalized=? UNION ALL SELECT 1 FROM form WHERE normalized=? LIMIT 1",arrayOf(language,norm(word),norm(word))).use{it.moveToFirst()}
    }
    override suspend fun lookup(language:String,word:String):List<LexicalHit> = withContext(Dispatchers.IO){
        if(language!=this@SQLiteLexicon.language)return@withContext emptyList()
        val normalized=norm(word)
        val direct=db.rawQuery("SELECT id,word,pos,payload FROM entry WHERE language=? AND normalized=? ORDER BY pos,id LIMIT 200",arrayOf(language,normalized)).use{c->
            buildList{while(c.moveToNext()){val e=entry(c);add(LexicalHit(e,if(e.word==word)LexicalMatch.EXACT else LexicalMatch.NORMALIZED,word))}}
        }
        val forms=db.rawQuery("SELECT e.id,e.word,e.pos,e.payload,f.surface,f.tags FROM form f JOIN entry e ON e.id=f.entry_id WHERE e.language=? AND f.normalized=? ORDER BY e.id,f.tags LIMIT 200",arrayOf(language,normalized)).use{c->
            buildList{while(c.moveToNext()){val tags=JSONArray(c.getString(5));add(LexicalHit(entry(c),LexicalMatch.INFLECTED,c.getString(4),(0 until tags.length()).map{tags.getString(it)}))}}
        }
        direct+forms.filter{f->direct.none{it.entry.id==f.entry.id}}
    }
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate> = withContext(Dispatchers.IO){
        if(language!=this@SQLiteLexicon.language)return@withContext emptyList()
        val normalized=norm(word)
        if(normalized.length !in 2..40)return@withContext emptyList()
        val points=normalized.codePoints().toArray()
        val keys=(listOf(normalized)+points.indices.map{i->String(points.filterIndexed{j,_->i!=j}.toIntArray(),0,points.size-1)}).distinct()
        val placeholders=keys.joinToString(","){"?"}
        db.rawQuery("SELECT DISTINCT s.normalized,s.frequency FROM deletion d JOIN spelling s ON s.normalized=d.word WHERE d.signature IN ($placeholders) ORDER BY s.frequency DESC,s.normalized LIMIT 1000",keys.toTypedArray()).use{c->
            buildList{while(c.moveToNext())add(SpellingCandidate(c.getString(0),c.getLong(1)))}
        }
    }
    fun validate(){
        db.rawQuery("PRAGMA quick_check(1)",null).use{require(it.moveToFirst() && it.getString(0)=="ok"){"Invalid dictionary database"}}
        for(sql in listOf("SELECT id,language,word,normalized,pos,payload FROM entry LIMIT 1",
            "SELECT normalized,entry_id,surface,tags FROM form LIMIT 1",
            "SELECT normalized,frequency FROM spelling LIMIT 1","SELECT signature,word FROM deletion LIMIT 1")){
            db.rawQuery(sql,null).use{it.moveToFirst()}
        }
        require(source.source.isNotBlank() && source.revision.isNotBlank() && source.license.isNotBlank())
    }
    override fun close(){db.close()}
}

