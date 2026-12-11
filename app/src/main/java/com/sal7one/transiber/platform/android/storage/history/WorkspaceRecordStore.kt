package com.sal7one.transiber.platform.android.storage.history

import android.content.Context
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import com.sal7one.hearth.core.workspace.WorkspaceInput
import com.sal7one.hearth.core.workspace.WorkspaceDirection
import java.io.File
import java.util.UUID

/** Working text and completed task records are user data, never part of portable engine settings. */
internal data class WorkspaceDraft(
    val input:WorkspaceInput=WorkspaceInput(),
    val output:String="",
    val source:String="",
    val target:String="",
    val original:String="",
    val revision:Long=-1,
){
    fun resultFor(input:WorkspaceInput,direction:WorkspaceDirection):String =
        output.takeIf{revision==input.revision && original==input.text && source==direction.source && target==direction.target}.orEmpty()
}

internal data class WorkspaceRecord(
    val id:String=UUID.randomUUID().toString(),
    val kind:String,
    val title:String="",
    val original:String,
    val translation:String="",
    val source:String="",
    val target:String="",
    val created:Long=System.currentTimeMillis(),
    val detail:String="",
    val requestedSide:Int?=null,
)

internal class WorkspaceRecordStore private constructor(context:Context){
    private val app=context.applicationContext
    // Draft is operational state. A single atomic preference edit retains both text and provenance.
    private val draft=app.getSharedPreferences("workspace-content",Context.MODE_PRIVATE)
    private val db by lazy {
        SQLiteDatabase.openOrCreateDatabase(File(app.noBackupFilesDir,"workspace-records.db"),null).apply{
            execSQL("CREATE TABLE IF NOT EXISTS records(id TEXT PRIMARY KEY,kind TEXT NOT NULL,title TEXT NOT NULL,original TEXT NOT NULL,translation TEXT NOT NULL,source TEXT NOT NULL,target TEXT NOT NULL,created INTEGER NOT NULL,detail TEXT NOT NULL)")
            execSQL("CREATE INDEX IF NOT EXISTS workspace_records_kind_created ON records(kind,created DESC)")
        }
    }
    private val revision= kotlinx.coroutines.flow.MutableStateFlow(0L)
    val changes:kotlinx.coroutines.flow.StateFlow<Long> = revision
    fun readDraft(limit:Int):WorkspaceDraft {
        val original=draft.getString("text","").orEmpty().take(WorkspaceInput.MAX_LIMIT)
        val input=WorkspaceInput(draft.getInt("side",0).coerceIn(0,1),original,draft.getLong("revision",0),
            limit.coerceIn(1,WorkspaceInput.MAX_LIMIT).coerceAtLeast(original.length))
        return WorkspaceDraft(input,draft.getString("output","").orEmpty(),draft.getString("output-source","").orEmpty(),
            draft.getString("output-target","").orEmpty(),draft.getString("output-original","").orEmpty(),draft.getLong("output-revision",-1))
    }
    fun writeDraft(input:WorkspaceInput,direction:WorkspaceDirection,output:String){
        draft.edit().putInt("side",input.activeSide).putString("text",input.text).putLong("revision",input.revision)
            .putString("output",output).putString("output-source",direction.source).putString("output-target",direction.target)
            .putString("output-original",input.text).putLong("output-revision",input.revision).apply()
    }
    @Synchronized fun record(record:WorkspaceRecord){
        require(record.kind in setOf("translation","file","image","screen"))
        require(record.original.length<=65536 && record.translation.length<=65536)
        if(record.original.isBlank() && record.translation.isBlank() && record.detail.isBlank())return
        db.beginTransaction()
        try{
            db.insertWithOnConflict("records",null,ContentValues().apply{
                put("id",record.id);put("kind",record.kind);put("title",record.title.take(512));put("original",record.original)
                put("translation",record.translation);put("source",record.source);put("target",record.target)
                put("created",record.created);put("detail",record.detail.take(1024))
            },SQLiteDatabase.CONFLICT_REPLACE).also{check(it!=-1L){"Unable to save workspace history"}}
            // Bound each category independently. Never evict a different category to save a translation.
            db.execSQL("DELETE FROM records WHERE kind=? AND id NOT IN (SELECT id FROM records WHERE kind=? ORDER BY created DESC,rowid DESC LIMIT 200)",arrayOf(record.kind,record.kind))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
        revision.value++
    }
    @Synchronized fun list(kinds:Set<String>):List<WorkspaceRecord>{
        if(kinds.isEmpty())return emptyList()
        val where=kinds.joinToString(","){"?"}
        return db.rawQuery("SELECT id,kind,title,original,translation,source,target,created,detail FROM records WHERE kind IN ($where) ORDER BY created DESC,rowid DESC",kinds.toTypedArray()).use{c->
            buildList{while(c.moveToNext())add(WorkspaceRecord(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getString(4),c.getString(5),c.getString(6),c.getLong(7),c.getString(8)))}
        }
    }
    @Synchronized fun delete(id:String){db.delete("records","id=?",arrayOf(id));revision.value++}
    @Synchronized fun rename(id:String,title:String){
        db.update("records",ContentValues().apply{put("title",title.trim().take(512))},"id=?",arrayOf(id));revision.value++
    }
    companion object{
        @Volatile private var instance:WorkspaceRecordStore?=null
        fun get(context:Context)=instance ?: synchronized(this){instance ?: WorkspaceRecordStore(context).also{instance=it}}
    }
}
