package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.text.Normalizer
import java.util.Locale

/** Only the SQLite transport varies by platform. SQL schema, normalization,
 * morphology, sense attribution, spelling and result construction are shared. */
interface ReadOnlyLanguageDatabase:AutoCloseable {
    fun query(sql:String,args:List<String> = emptyList()):List<List<String>>
}
fun languageDatabaseMetadata(db:ReadOnlyLanguageDatabase):Map<String,String> {
    require(db.query("PRAGMA user_version").single().single()=="1"){"Unsupported language database version"}
    val rows=db.query("SELECT key,value FROM metadata LIMIT 65")
    require(rows.size<=64 && rows.map{it[0]}.distinct().size==rows.size)
    return rows.associate{it[0] to it[1]}.also{m->
        require(m["schema"]=="1" && m["format"] in setOf("hearth.lexicon","hearth.morphology"))
        require(m["language"]?.matches(Regex("[a-zA-Z0-9-]{2,32}"))==true)
        require(listOf("source","revision","license","gloss_language").all{!m[it].isNullOrBlank()})
    }
}
class LanguageDatabaseReader(private val db:ReadOnlyLanguageDatabase):LexiconReader {
    val metadata:Map<String,String>
    val language:String
    val source:LexiconSource
    val morphology:Boolean
    private val hasSpelling:Boolean
    init {
        try{
            metadata=languageDatabaseMetadata(db)
            language=metadata.getValue("language")
            morphology=metadata.getValue("format")=="hearth.morphology"
            source=LexiconSource(metadata.getValue("source"),metadata.getValue("revision"),metadata.getValue("license"),metadata.getValue("gloss_language"))
            hasSpelling=db.query("SELECT count(*) FROM sqlite_master WHERE type='table' AND name IN ('spelling','deletion')").single().single()=="2"
        }catch(e:Throwable){db.close();throw e}
    }
    private fun norm(value:String)=Normalizer.normalize(value.trim(),Normalizer.Form.NFC).lowercase(Locale.ROOT).replace('’','\'')
    private fun JsonObject.objects(key:String)=(get(key) as? JsonArray).orEmpty().mapNotNull{it as? JsonObject}
    private fun JsonObject.strings(key:String)=(get(key) as? JsonArray).orEmpty().mapNotNull{(it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)}
    private fun JsonObject.string(key:String,fallback:String="")=(get(key) as? JsonPrimitive)?.contentOrNull ?: fallback
    private fun JsonObject.words(key:String)=objects(key).mapNotNull{it.string("word").takeIf(String::isNotBlank)}
    private fun stringArray(text:String)=Json.parseToJsonElement(text).jsonArray.map{it.jsonPrimitive.content}
    private fun entry(row:List<String>):LexicalEntry {
        val payload=row[3]
        val json=Json.parseToJsonElement(payload).jsonObject
        val sourceSenses=json.objects("senses")
        val senses=sourceSenses.map{s->
            val glosses=s.strings("glosses")
            val linked=json.objects("translations").filter{tr->
                val label=tr.string("sense")
                label.isNotBlank() && label in glosses && sourceSenses.count{label in it.strings("glosses")}==1
            }
            val translations=(s.objects("translations")+linked).mapNotNull{tr->
                val code=tr.string("lang_code",tr.string("code"));val text=tr.string("word")
                if(code.isBlank() || text.isBlank())null else LexicalTranslation(code,text)
            }.distinct()
            LexicalSense(glosses,(s.strings("tags")+s.strings("raw_tags")).distinct(),translations,s.objects("examples").mapNotNull{ex->
                ex.string("text").takeIf(String::isNotBlank)?.let{LexicalExample(it,ex.string("translation",ex.string("english")).takeIf(String::isNotBlank))}
            },s.words("synonyms"),s.words("antonyms"),s.words("form_of"))
        }
        return LexicalEntry(row[0],row[1],language,row[2],payload,source,senses,
            json.objects("sounds").mapNotNull{sound->sound.string("ipa").takeIf(String::isNotBlank) ?: sound.string("pinyin").takeIf(String::isNotBlank)?.let{"Pinyin: $it"}}.distinct())
    }
    override suspend fun hasWord(language:String,word:String):Boolean=withContext(Dispatchers.IO){
        if(morphology || language!=this@LanguageDatabaseReader.language)return@withContext false
        val key=norm(word)
        db.query("SELECT 1 FROM entry WHERE language=? AND normalized=? UNION ALL SELECT 1 FROM form WHERE normalized=? LIMIT 1",listOf(language,key,key)).isNotEmpty()
    }
    override suspend fun lookup(language:String,word:String):List<LexicalHit> = withContext(Dispatchers.IO){
        if(morphology || language!=this@LanguageDatabaseReader.language)return@withContext emptyList()
        val key=norm(word)
        val direct=db.query("SELECT id,word,pos,payload FROM entry WHERE language=? AND normalized=? ORDER BY pos,id LIMIT 200",listOf(language,key))
            .map{val e=entry(it);LexicalHit(e,if(e.word==word)LexicalMatch.EXACT else LexicalMatch.NORMALIZED,word)}
        val forms=db.query("SELECT e.id,e.word,e.pos,e.payload,f.surface,f.tags FROM form f JOIN entry e ON e.id=f.entry_id WHERE e.language=? AND f.normalized=? ORDER BY e.id,f.tags LIMIT 200",listOf(language,key))
            .map{LexicalHit(entry(it),LexicalMatch.INFLECTED,it[4],stringArray(it[5]))}
        direct+forms.filter{f->direct.none{it.entry.id==f.entry.id}}
    }
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate> = withContext(Dispatchers.IO){
        if(language!=this@LanguageDatabaseReader.language || !hasSpelling)return@withContext emptyList()
        val normalized=norm(word)
        if(normalized.length !in 2..40)return@withContext emptyList()
        val points=normalized.codePoints().toArray()
        val keys=(listOf(normalized)+points.indices.map{i->String(points.filterIndexed{j,_->i!=j}.toIntArray(),0,points.size-1)}).distinct()
        val placeholders=keys.joinToString(","){"?"}
        db.query("SELECT DISTINCT s.normalized,s.frequency FROM deletion d JOIN spelling s ON s.normalized=d.word WHERE d.signature IN ($placeholders) ORDER BY s.frequency DESC,s.normalized LIMIT 1000",keys)
            .map{SpellingCandidate(it[0],it[1].toLong())}
    }
    override suspend fun analyze(language:String,word:String):List<MorphologyHit> = withContext(Dispatchers.IO){
        if(!morphology || language!=this@LanguageDatabaseReader.language)return@withContext emptyList()
        db.query("SELECT lemma,features FROM morphology WHERE surface=? LIMIT 80",listOf(norm(word)))
            .map{MorphologyHit(word,it[0],stringArray(it[1]),source)}
    }
    fun validate(){
        require(db.query("PRAGMA quick_check(1)")==listOf(listOf("ok"))){"Invalid language database"}
        if(morphology){
            require(db.query("SELECT surface,lemma,features FROM morphology LIMIT 1").isNotEmpty())
        }else{
            require(hasSpelling)
            for(sql in listOf("SELECT id,language,word,normalized,pos,payload FROM entry LIMIT 1",
                "SELECT normalized,entry_id,surface,tags FROM form LIMIT 1",
                "SELECT normalized,frequency FROM spelling LIMIT 1","SELECT signature,word FROM deletion LIMIT 1"))db.query(sql)
        }
    }
    override fun close(){db.close()}
}
class CombinedLanguageReader(private val readers:List<LexiconReader>):LexiconReader {
    override suspend fun lookup(language:String,word:String)=readers.flatMap{it.lookup(language,word)}
        .distinctBy{it.entry.id to it.entry.source}
    override suspend fun candidates(language:String,word:String)=readers.flatMap{it.candidates(language,word)}
        .groupBy{it.word}.values.map{items->items.maxBy{it.frequency}}
    override suspend fun analyze(language:String,word:String)=readers.flatMap{it.analyze(language,word)}.distinct()
    override suspend fun hasWord(language:String,word:String)=readers.any{it.hasWord(language,word)}
    override fun close(){readers.forEach{runCatching{it.close()}}}
}
