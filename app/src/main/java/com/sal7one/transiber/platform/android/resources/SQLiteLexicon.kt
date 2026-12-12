package com.sal7one.transiber.platform.android.resources

import android.database.sqlite.SQLiteDatabase
import com.sal7one.hearth.core.resources.*
import com.sal7one.hearth.core.tasks.LexiconReader
import java.io.File

/** Android owns only the read-only SQLite transport. */
internal class AndroidLanguageDatabase(file:File):ReadOnlyLanguageDatabase {
    private val db=SQLiteDatabase.openDatabase(file.absolutePath,null,SQLiteDatabase.OPEN_READONLY)
    override fun query(sql:String,args:List<String>):List<List<String>> =
        db.rawQuery(sql,args.toTypedArray()).use{c->
            buildList{while(c.moveToNext()){
                check(size<1024){"Language database query exceeded its row bound"}
                add((0 until c.columnCount).map{c.getString(it).orEmpty()})
            }}
        }
    override fun close(){db.close()}
}
internal fun readLanguageDatabaseMetadata(file:File)=AndroidLanguageDatabase(file).use(::languageDatabaseMetadata)
internal fun openLanguageDatabase(file:File,morphology:Boolean):LanguageDatabaseReader =
    LanguageDatabaseReader(AndroidLanguageDatabase(file)).also{
        if(it.morphology!=morphology){it.close();error("Language resource has the wrong database format")}
    }
internal class SQLiteLexicon private constructor(private val reader:LanguageDatabaseReader):LexiconReader by reader {
    constructor(file:File):this(openLanguageDatabase(file,false))
    fun validate()=reader.validate()
}
