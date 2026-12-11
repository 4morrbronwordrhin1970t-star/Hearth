package com.sal7one.transiber.platform.android.resources.downloads

import com.sal7one.transiber.platform.android.runtime.DownloadSessionPort

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

internal object DownloadRunner {
    fun ariaAvailable(context: Context): Boolean = Aria2Backend.available(context)
    val running get() = DownloadSessionPort.running
    fun start(context: Context) { ContextCompat.startForegroundService(context, DownloadSessionPort.intent(context)) }
    fun cancel(id: Long) { DownloadSessionPort.jobs[id]?.cancel() }
}
