package com.sal7one.transiber.platform.android.runtime

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.sal7one.transiber.platform.android.storage.captions.CaptionSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import java.util.concurrent.ConcurrentHashMap

/** Android component contracts. Services publish state; callers send explicit IPC commands. */
internal object AppEntryPort {
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.MainActivity")
    fun openOverlayControls(context:Context)=context.startActivity(Intent().setClassName(context,"com.sal7one.transiber.caption.OverlayControlsActivity"))
    fun startCaptions(context:Context,source:CaptionSource?=null)=context.startActivity(
        Intent().setClassName(context,"com.sal7one.transiber.caption.CaptionStartActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("chosen_source",source?.name))
}

data class CaptionSessionState(
    val running: Boolean = false,
    val paused: Boolean = false,
    val overlayVisible: Boolean = false,
    val error: String? = null,
)

/** Owns one consent, recorder, caption engine and overlay. Commands run on Main. */
internal object CaptionSessionPort {
    internal val sessionState=MutableStateFlow(CaptionSessionState())
    val session:StateFlow<CaptionSessionState> = sessionState
    internal val runningState=MutableStateFlow(false)
    val running:StateFlow<Boolean> = runningState
    internal val transcriptState=MutableStateFlow(com.sal7one.transiber.features.captions.CaptionEngineController.State())
    val transcript:StateFlow<com.sal7one.transiber.features.captions.CaptionEngineController.State> = transcriptState
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.caption.CaptionCaptureService")
const val ACTION_START = "com.sal7one.transiber.caption.START"
const val ACTION_STOP = "com.sal7one.transiber.caption.STOP"
const val ACTION_SHOW = "com.sal7one.transiber.caption.SHOW"
const val ACTION_CENTER = "com.sal7one.transiber.caption.CENTER"
const val ACTION_PAUSE = "com.sal7one.transiber.caption.PAUSE"
const val ACTION_PAUSE_ONLY = "com.sal7one.transiber.caption.PAUSE_ONLY"
const val ACTION_RESUME = "com.sal7one.transiber.caption.RESUME"
const val ACTION_SILENCE = "com.sal7one.transiber.caption.SILENCE"
const val ACTION_SETTINGS = "com.sal7one.transiber.caption.SETTINGS"
const val ACTION_VISIBILITY = "com.sal7one.transiber.caption.VISIBILITY"
const val EXTRA_SOURCE = "source"
const val EXTRA_PROJECTION_RESULT = "projection_result"
        fun stopCaptions(context: Context) {
            context.startService(intent(context).setAction(ACTION_STOP))
        }
        fun show(context: Context) {
            context.startService(intent(context).setAction(ACTION_SHOW))
        }
        fun toggleVisibility(context: Context) = command(context, ACTION_VISIBILITY)
        fun togglePause(context: Context) = command(context, ACTION_PAUSE)
        fun silence(context: Context) = command(context, ACTION_SILENCE)
        private fun command(context: Context, action: String) {
            if (running.value) context.startService(intent(context).setAction(action))
        }
        fun start(context: Context, source: CaptionSource, projectionResult: Intent?) {
            context.stopService(ReadingSessionPort.intent(context))
            androidx.core.content.ContextCompat.startForegroundService(context,
                intent(context).setAction(ACTION_START)
                    .putExtra(EXTRA_SOURCE, source).putExtra(EXTRA_PROJECTION_RESULT, projectionResult))
        }
        fun stop(context: Context) {
            context.startService(intent(context).setAction(ACTION_STOP))
        }

}

internal object ReadingSessionPort {
    internal val runningState=MutableStateFlow(false)
    val running:StateFlow<Boolean> = runningState
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.reading.ReadingOverlayService")
    suspend fun stopAndAwait(context:Context){
        context.stopService(intent(context))
        withTimeout(30_000){running.first{!it}}
    }
    fun recover(context:Context){context.startService(intent(context).setAction("recover"))}
}

internal object DownloadSessionPort {
    @Volatile var running=false
    val jobs=ConcurrentHashMap<Long,Job>()
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.downloads.DownloadService")
}

internal object BenchmarkSessionPort {
    const val ACTION_START="com.sal7one.transiber.benchmark.START"
    const val EXTRA_RUN="benchmark-run-id"
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.benchmark.BenchmarkRunService")
    fun workerIntent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.benchmark.BenchmarkWorkerService")
}
