package com.sal7one.transiber.platform.android.runtime

import android.content.Context
import android.content.Intent
import kotlinx.coroutines.Job
import java.util.concurrent.ConcurrentHashMap

/** Download service state and command identity, independent of capture sessions. */
internal object DownloadSessionPort {
    @Volatile var running=false
    val jobs=ConcurrentHashMap<Long,Job>()
    fun intent(context:Context)=Intent().setClassName(context,"com.sal7one.transiber.downloads.DownloadService")
}

