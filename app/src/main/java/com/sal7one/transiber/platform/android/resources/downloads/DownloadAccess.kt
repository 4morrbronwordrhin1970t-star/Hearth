package com.sal7one.transiber.platform.android.resources.downloads

import android.app.DownloadManager
import android.net.Uri
import org.json.JSONObject

data class FileDownload(val id: Long, val title: String, val status: Int, val reason: Int, val bytes: Long, val total: Long,
 val phase: String = "", val error: String = "", val location: String = "", val installedId: String = "", val modelId: String = "",
 val backend: String = "", val connections: Int = 1, val bytesPerSecond: Long = 0, val transferMillis: Long = 0,
 val transferredBytes: Long = 0, val retryCount: Int = 0, val networkWait: Boolean = false,
 val verificationBytes: Long = 0, val verificationTotal: Long = 0, val preparingQueued: Boolean = false,
 val preparationAction: String = "", val backendNotice: String = "") {
 val complete: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
 val failed: Boolean get() = status == DownloadManager.STATUS_FAILED
 val installing get() = phase in setOf("Installing", "Verifying")
 val paused get() = phase == "Paused"
 val installed get() = phase == "Installed"
 val active get() = phase in setOf("Waiting", "Downloading", "Verifying", "Installing") || (!complete && !failed && id > 0)
}

enum class DownloadHealth { VERIFIED, INCOMPLETE, UNVERIFIED, CHANGED, MISSING, NOT_INSTALLED }
data class DownloadInspection(val original: DownloadHealth, val installed: DownloadHealth,
 val originalError: String? = null, val installedError: String? = null)

/** Package installers depend on transfer records, not on the orchestration facade. */
interface DownloadAccess {
    val folderUri: Uri?
    fun list():List<FileDownload>
    fun record(id:Long):JSONObject?
    fun uri(id:Long):Uri
    fun enqueue(spec:DownloadSpec,modelPackage:Boolean=false,installModelId:String="",duplicate:Boolean=false):Long
}
