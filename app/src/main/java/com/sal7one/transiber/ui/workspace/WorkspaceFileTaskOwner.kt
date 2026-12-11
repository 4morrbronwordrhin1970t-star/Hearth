package com.sal7one.transiber.ui.workspace

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sal7one.hearth.core.modules.*
import com.sal7one.hearth.core.workspace.WorkspaceTask
import com.sal7one.transiber.platform.android.extensions.AndroidOfflineProviders
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecord
import com.sal7one.transiber.platform.android.storage.history.WorkspaceRecordStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect

/** One file task survives returning to the workspace, settings and Android configuration changes.
 * It is explicitly cancelled/reset, never disposed just because a screen disappears.
 */
internal class WorkspaceFileTaskOwner(context:Context):AutoCloseable{
    private val app=context.applicationContext
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val records=WorkspaceRecordStore.get(app)
    var session by mutableStateOf(OfflineTaskSession<Uri>(scope));private set
    var file by mutableStateOf<Uri?>(null)
    var text by mutableStateOf("")
    var inputType by mutableStateOf("text")
    var source by mutableStateOf("en")
    var target by mutableStateOf("ar")
    var kind by mutableStateOf("translation")
    var translation by mutableStateOf(true)
    var voice by mutableStateOf(false)
    var selectedProvider by mutableStateOf<OfflineTaskChoice?>(null)
    var origin by mutableStateOf<WorkspaceTask?>(null);private set
    var title by mutableStateOf("")
    var mime by mutableStateOf("")
    var inputError by mutableStateOf<String?>(null)
    var readingFile by mutableStateOf(false);private set
    var configured by mutableStateOf(false);private set
    var initialText by mutableStateOf("")
    private var readJob:Job?=null
    private var historyJob:Job?=null
    private var loaded=false
    private data class RunInput(val original:String,val source:String,val target:String,val title:String,val side:Int?)
    private var runInput:RunInput?=null
    fun run(){
        runInput=RunInput(text,source,target,title,origin?.direction?.activeSide)
        session.run()
    }
    init{observe()}
    fun begin(uri:Uri?,value:String?,from:String,to:String,task:WorkspaceTask?=null):Boolean{
        if(session.state.value.busy || readingFile)return false
        session.close();historyJob?.cancel()
        session=OfflineTaskSession(scope);loaded=false;runInput=null
        file=null;text=value.orEmpty();initialText=text;inputType=if(uri==null||value!=null)"text" else "file"
        source=from;target=to;origin=task;kind="translation";translation=true;voice=false;selectedProvider=null
        inputError=null;title="";mime="";configured=true
        observe()
        if(uri!=null)attach(uri,value)
        return true
    }
    fun attach(uri:Uri,knownText:String?=null){
        if(session.state.value.busy || readingFile)return
        runCatching{app.contentResolver.takePersistableUriPermission(uri,android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)}
        file=uri;inputError=null;selectedProvider=null;configured=true
        readingFile=true
        readJob=scope.launch{
            try{
                val data=withContext(Dispatchers.IO){
                    val type=app.contentResolver.getType(uri).orEmpty()
                    val name=runCatching{app.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use{c->if(c.moveToFirst())c.getString(0)else null}}.getOrNull() ?: uri.lastPathSegment.orEmpty()
                    val value=knownText ?: if(type.startsWith("text/"))app.contentResolver.openInputStream(uri)?.use{stream->
                        val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
                        while(true){val n=stream.read(buffer);if(n<0)break;require(out.size()+n<=OfflineExtensionProtocol.MAX_TEXT_BYTES){"Text exceeds 64 KiB; select a smaller file or a compatible extension"};out.write(buffer,0,n)}
                        Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(out.toByteArray())).toString()
                    }else null
                    Triple(type,name,value)
                }
                mime=data.first;title=data.second
                inputType=if(data.third==null)"file"else "text"
                text=data.third.orEmpty();initialText=text
                kind=when{inputType=="text"->"translation";mime.startsWith("image/")->"ocr";mime.startsWith("audio/")->"asr";else->""}
            }catch(e:CancellationException){throw e}
            catch(e:Exception){inputType="file";kind="";inputError=e.message ?: e.toString()}
            finally{readingFile=false}
        }
    }
    fun refresh(force:Boolean=false){
        if(session.state.value.busy || loaded && !force)return
        loaded=true;session.loadNative{AndroidOfflineProviders.installed(app)}
    }
    private fun observe(){
        val current=session
        historyJob=scope.launch{
            var saved=""
            current.state.collect{state->
                val run=state.execution ?: return@collect
                val status=when{!run.finished->"running";run.successful->"complete";run.error!=null->"failed";else->"cancelled"}
                val captured=runInput ?: return@collect
                val recognized=run.stages.firstOrNull{it.kind==OfflineTaskKind.RECOGNITION && it.status==OfflineStageStatus.COMPLETE}
                val original=recognized?.text ?: captured.original
                val translated=run.stages.firstOrNull{it.kind==OfflineTaskKind.TRANSLATION}?.text.orEmpty()
                val marker=run.id+status+original.hashCode()+translated.hashCode()
                if(marker==saved)return@collect
                val entry=WorkspaceRecord(id=run.id,kind="file",title=captured.title,original=original,translation=translated,
                    source=recognized?.language ?: captured.source,target=run.stages.firstOrNull{it.kind==OfflineTaskKind.TRANSLATION}?.language.orEmpty(),created=run.started,detail=status+(run.error?.let{" · "+it}.orEmpty()))
                try{withContext(Dispatchers.IO){records.record(entry)};saved=marker}
                catch(e:CancellationException){throw e}catch(e:Exception){inputError=e.message ?: e.toString()}
            }
        }
    }
    fun result():WorkspaceRecord?{
        val execution=session.state.value.execution ?: return null
        val recognized=execution.stages.firstOrNull{it.kind==OfflineTaskKind.RECOGNITION && it.status==OfflineStageStatus.COMPLETE}
        val translated=execution.stages.firstOrNull{it.kind==OfflineTaskKind.TRANSLATION && it.status==OfflineStageStatus.COMPLETE}
        val captured=runInput ?: return null
        val original=recognized?.text ?: captured.original
        if(original.isBlank())return null
        return WorkspaceRecord(id=execution.id,kind="file",title=captured.title,original=original,
            translation=translated?.text.orEmpty(),source=recognized?.language ?: captured.source,target=translated?.language.orEmpty(),
            created=execution.started,requestedSide=captured.side)
    }
    override fun close(){readJob?.cancel();session.close();scope.cancel()}
}
