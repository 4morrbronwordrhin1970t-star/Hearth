package com.sal7one.hearth.core.resources

import com.sal7one.hearth.core.tasks.*
import kotlinx.coroutines.flow.*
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
    val hasSpelling:Boolean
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
    /** Existing publisher payloads contain labelled IPA, Chinese readings and
     * alternative transcription schemes. Keep their original distinctions.
     * Never infer an inflected word's sounds from its lemma. */
    private fun pronunciations(json:JsonObject,pos:String):List<String>{
        data class Reading(val priority:Int,val text:String)
        return json.objects("sounds").flatMap{sound->
            val tags=(sound.strings("tags")+sound.strings("raw_tags")).distinct()
            val poses=sound.strings("poses")
            if(poses.isNotEmpty() && poses.none{it==pos || it.substringBeforeLast(' ')==pos})return@flatMap emptyList()
            val label=(tags.filter{it !in setOf("IPA","Pinyin","Bopomofo","Jyutping","pinyin")}+poses.filter{it!=pos && it.substringBeforeLast(' ')==pos}).distinct()
            val chinese=sound.string("zh_pron")
            val notation=when{
                "Pinyin" in tags->"Pinyin"
                "Bopomofo" in tags->"Bopomofo"
                "Jyutping" in tags->"Jyutping"
                else->"Reading"
            }
            val chineseLabel=if(notation=="Reading")tags else label
            val priority=if(language=="zh"){
                if("Mandarin" in tags && "Standard-Chinese" in tags)0 else if("Mandarin" in tags)1 else 2
            }else 0
            fun reading(kind:String,value:String,labels:List<String>,rank:Int):Reading?{
                if(value.none{it.isLetterOrDigit()} || value.length>512 || value.any{it=='\n'||it=='\r'})return null
                return Reading(rank,kind+(if(labels.isEmpty())"" else " ("+labels.joinToString(", ")+")")+": "+value)
            }
            listOfNotNull(
                reading("IPA",sound.string("ipa"),label,priority*10),
                reading("Pinyin",sound.string("pinyin"),label,priority*10+1),
                reading(notation,chinese,chineseLabel,priority*10+1),
                reading("enPR",sound.string("enpr"),label,priority*10+5)
            )
        }.sortedBy{it.priority}.map{it.text}.distinct()
    }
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
        val assigned=senses.flatMap{it.translations}.toSet()
        val unassigned=json.objects("translations").mapNotNull{tr->
            val code=tr.string("lang_code",tr.string("code"));val value=tr.string("word")
            if(code.isBlank() || value.isBlank())null else LexicalTranslation(code,value)
        }.distinct().filterNot{it in assigned}
        return LexicalEntry(row[0],row[1],language,row[2],payload,source,senses,
            pronunciations(json,row[2]),
            unassigned,(json.words("related")+json.words("derived")+json.words("synonyms")+json.words("antonyms")).distinct(),
            json.string("etymology_text").takeIf{it.isNotBlank()})
    }
    override suspend fun hasWord(language:String,word:String):Boolean=withContext(Dispatchers.IO){
        if(morphology || language!=this@LanguageDatabaseReader.language)return@withContext false
        val key=norm(word)
        db.query("SELECT 1 FROM entry WHERE language=? AND normalized=? UNION ALL SELECT 1 FROM form WHERE normalized=? LIMIT 1",listOf(language,key,key)).isNotEmpty()
    }
    /** Legacy publisher entries sometimes repeat exactly the same inflection table
     * under a derived surface form. Only suppress a reverse link when the table
     * itself identifies a different owner AND that same-POS owner has an identical
     * source table in this database. Keep the actual entry and its own readings. */
    private fun ownsFormTable(word:String,pos:String,payload:String):Boolean{
        val json=Json.parseToJsonElement(payload).jsonObject
        val forms=json.objects("forms")
        fun tags(form:JsonObject)=(form.strings("tags")+form.strings("raw_tags")).map{it.lowercase(Locale.ROOT)}
        val self=norm(word)
        val canonical=forms.filter{"canonical" in tags(it)}.map{norm(it.string("form"))}.filter{it.isNotBlank()}.toSet()
        val singular=if(canonical.isEmpty() && pos.equals("noun",true) &&
            forms.any{norm(it.string("form"))==self && "plural" in tags(it) &&
                "singular" !in tags(it)} &&
            forms.none{norm(it.string("form"))==self && "singular" in tags(it)})
            forms.filter{"singular" in tags(it) && "plural" !in tags(it)}
                .map{norm(it.string("form"))}.filter{it.isNotBlank()}.toSet() else emptySet()
        val owner=(canonical.ifEmpty{singular}).singleOrNull()?:return true
        if(owner==self)return true
        return db.query("SELECT payload FROM entry WHERE language=? AND normalized=? AND pos=?",listOf(language,owner,pos))
            .none{Json.parseToJsonElement(it.single()).jsonObject.objects("forms")==forms}
    }
    override suspend fun lookup(language:String,word:String):List<LexicalHit> = withContext(Dispatchers.IO){
        if(morphology || language!=this@LanguageDatabaseReader.language)return@withContext emptyList()
        val key=norm(word)
        val direct=db.query("SELECT id,word,pos,payload FROM entry WHERE language=? AND normalized=? ORDER BY pos,id LIMIT 200",listOf(language,key))
            .map{val e=entry(it);LexicalHit(e,if(e.word==word)LexicalMatch.EXACT else LexicalMatch.NORMALIZED,word)}
        val forms=db.query("SELECT e.id,e.word,e.pos,e.payload,f.surface,f.tags FROM form f JOIN entry e ON e.id=f.entry_id WHERE e.language=? AND f.normalized=? ORDER BY e.id,f.tags LIMIT 200",listOf(language,key))
            .filter{ownsFormTable(it[1],it[2],it[3])}
            .map{LexicalHit(entry(it),LexicalMatch.INFLECTED,it[4],stringArray(it[5]))}
        direct+forms.filter{f->direct.none{it.entry.id==f.entry.id}}
    }
    override fun comparisonForm(word:String)=norm(word)
    override fun accentKey(word:String)=Normalizer.normalize(norm(word),Normalizer.Form.NFD).replace(Regex("""\p{M}+"""),"")
    override suspend fun contains(language:String,word:String):Boolean?=withContext(Dispatchers.IO){
        if(language!=this@LanguageDatabaseReader.language || !hasSpelling)return@withContext null
        val key=norm(word)
        if(db.query("SELECT 1 FROM spelling WHERE normalized=? LIMIT 1",listOf(key)).isNotEmpty())return@withContext true
        if(!morphology && db.query("SELECT 1 FROM form WHERE normalized=? LIMIT 1",listOf(key)).isNotEmpty())return@withContext true
        if(morphology && db.query("SELECT 1 FROM morphology WHERE surface=? LIMIT 1",listOf(key)).isNotEmpty())return@withContext true
        false
    }
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate> = withContext(Dispatchers.IO){
        if(language!=this@LanguageDatabaseReader.language || !hasSpelling)return@withContext emptyList()
        val normalized=norm(word)
        if(normalized.length !in 2..40 || normalized.any{it.isWhitespace()})return@withContext emptyList()
        val points=normalized.codePoints().toArray()
        fun signature(first:Int,second:Int=-1):String{
            val kept=points.filterIndexed{i,_->i!=first && i!=second}.toIntArray()
            return String(kept,0,kept.size)
        }
        fun lookup(keys:List<String>):List<SpellingCandidate>{
            if(keys.isEmpty())return emptyList()
            val placeholders=keys.joinToString(","){"?"}
            return db.query("SELECT DISTINCT s.normalized,s.frequency FROM deletion d JOIN spelling s ON s.normalized=d.word WHERE d.signature IN ($placeholders) ORDER BY s.frequency DESC,s.normalized LIMIT 1000",keys)
                .map{SpellingCandidate(it[0],it[1].toLong())}
        }
        val primary=lookup((listOf(normalized)+points.indices.map{signature(it)}).distinct())
        // Legacy packs store self and single-delete signatures. A separate two-delete
        // query recovers two extra input letters and mixed insertion errors without
        // rebuilding immutable packs. At most 780 keys, below SQLite's 999-bind limit.
        // Do not let the wider candidate set displace the primary one before ranking.
        val extended=if(normalized.length>=5 && points.size>=3)lookup(buildList{
            for(i in points.indices)for(j in i+1 until points.size)add(signature(i,j))
        }.distinct())else emptyList()
        val candidates=(primary+extended).distinctBy{it.word}
        if(morphology)return@withContext candidates
        // The index uses normalized keys; a replacement must retain the
        // attested spelling, including capitalized nouns and proper names.
        val sourceWords=candidates.map{it.word}.chunked(400).flatMap{keys->
            val placeholders=keys.joinToString(","){"?"}
            db.query("SELECT DISTINCT normalized,word FROM entry WHERE language=? AND normalized IN ($placeholders)",listOf(language)+keys)+
                db.query("SELECT DISTINCT f.normalized,f.surface FROM form f JOIN entry e ON e.id=f.entry_id WHERE e.language=? AND f.normalized IN ($placeholders)",listOf(language)+keys)
        }.groupBy({it[0]},{it[1]})
        candidates.flatMap{candidate->
            val forms=sourceWords[candidate.word].orEmpty().filter{norm(it)==candidate.word}.distinct()
            forms.ifEmpty{listOf(candidate.word)}.map{candidate.copy(word=it)}
        }
    }
    override suspend fun analyze(language:String,word:String):List<MorphologyHit> = withContext(Dispatchers.IO){
        if(!morphology || language!=this@LanguageDatabaseReader.language)return@withContext emptyList()
        db.query("SELECT lemma,features FROM morphology WHERE surface=? LIMIT 80",listOf(norm(word)))
            .map{MorphologyHit(word,it[0],stringArray(it[1]),source)}
    }
    override suspend fun forms(language:String,lemma:String,limit:Int)=formBatch(language,lemma,limit,0)
    override fun allForms(language:String,lemma:String):Flow<MorphologyHit> = flow {
        var offset=0
        do {
            val rows=formBatch(language,lemma,201,offset)
            for(row in rows)emit(row)
            offset+=rows.size
        }while(rows.size==201)
    }
    private suspend fun formBatch(language:String,lemma:String,limit:Int,offset:Int):List<MorphologyHit> = withContext(Dispatchers.IO){
        require(limit in 1..201 && offset>=0)
        if(language!=this@LanguageDatabaseReader.language)return@withContext emptyList()
        val key=norm(lemma)
        if(morphology){
            // Old publisher packs have a surface index only. This bounded, opt-in lookup
            // uses the original lemma column without rewriting the immutable database.
            val rows=db.query("SELECT surface,lemma,features FROM morphology WHERE lemma=? OR lemma=? ORDER BY features,surface,lemma LIMIT $limit OFFSET $offset",listOf(lemma,key))
            rows.map{MorphologyHit(it[0],it[1],stringArray(it[2]),source)}
        }else{
            // Apply ownership before logical pagination. Advance by raw rows so
            // excluded duplicate tables cannot terminate a page early.
            var rawOffset=0L
            var accepted=0L
            val result=mutableListOf<MorphologyHit>()
            val owners=mutableMapOf<String,Boolean>()
            while(result.size<limit){
                val rows=db.query("SELECT f.surface,e.word,f.tags,e.id,e.pos,e.payload FROM entry e JOIN form f ON e.id=f.entry_id WHERE e.language=? AND e.normalized=? ORDER BY f.tags,f.surface,e.id LIMIT 201 OFFSET $rawOffset",
                    listOf(language,key))
                for(row in rows){
                    if(!owners.getOrPut(row[3]){ownsFormTable(row[1],row[4],row[5])})continue
                    if(accepted++<offset.toLong())continue
                    result+=MorphologyHit(row[0],row[1],stringArray(row[2]),source)
                    if(result.size==limit)break
                }
                if(rows.size<201)break
                rawOffset+=rows.size
            }
            result
        }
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
        if(morphology && hasSpelling){
            db.query("SELECT normalized,frequency FROM spelling LIMIT 1")
            db.query("SELECT signature,word FROM deletion LIMIT 1")
        }
    }
    override fun close(){db.close()}
}
class CombinedLanguageReader(private val readers:List<LexiconReader>):LexiconReader {
    override suspend fun lookup(language:String,word:String)=readers.flatMap{it.lookup(language,word)}
        .distinctBy{it.entry.id to it.entry.source}
    override fun comparisonForm(word:String)=readers.firstOrNull()?.comparisonForm(word)?:word.lowercase()
    override fun accentKey(word:String)=readers.firstOrNull()?.accentKey(word)?:comparisonForm(word)
    override suspend fun contains(language:String,word:String):Boolean?{
        var known=false
        for(reader in readers){
            when(reader.contains(language,word)){true->return true;false->known=true;null->Unit}
        }
        return if(known)false else null
    }
    override suspend fun candidates(language:String,word:String):List<SpellingCandidate> {
        val results=readers.flatMap{reader->reader.candidates(language,word).map{reader to it}}
        return results.groupBy{comparisonForm(it.second.word)}.values.flatMap{items->
            // A morphology-only normalized index must not replace a spelling
            // actually supplied by a dictionary; retain the frequency evidence.
            val lexical=items.filter{(reader,_)->reader is LanguageDatabaseReader && !reader.morphology}
            val frequency=items.maxOf{it.second.frequency}
            lexical.ifEmpty{items}.map{it.second.copy(frequency=frequency)}.distinctBy{it.word}
        }
    }
    override suspend fun analyze(language:String,word:String)=readers.flatMap{it.analyze(language,word)}.distinct()
    override fun allForms(language:String,lemma:String):Flow<MorphologyHit> = flow {
        for(reader in readers)emitAll(reader.allForms(language,lemma))
    }
    override suspend fun forms(language:String,lemma:String,limit:Int)=readers.flatMap{it.forms(language,lemma,limit)}.distinct().take(limit)
    override suspend fun hasWord(language:String,word:String)=readers.any{it.hasWord(language,word)}
    override fun close(){readers.forEach{runCatching{it.close()}}}
}
