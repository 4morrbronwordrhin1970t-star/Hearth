package com.sal7one.transiber.platform.android.resources.downloads

/** Identity for a transport artifact; catalog IDs, never display filenames, own installation. */
internal data class DownloadAsset(val id: String, val url: String, val bytes: Long, val sha256: String,
                                  val installedBytes: Long?, val ranges: List<LongRange> = emptyList(), val sourceBytes: Long? = null) {
    fun pin()=com.sal7one.hearth.core.registry.ResourcePin(id,url,bytes,sha256,
        if("/resolve/" in url)url.substringAfter("/resolve/").substringBefore('/') else
            if("/releases/download/" in url)url.substringAfter("/releases/download/").substringBefore('/') else null,
        sourceBytes,ranges)
}

/** The same pinned starter transfer is used for registration and download. */
internal fun starterDownloadAsset(part:com.sal7one.hearth.core.modules.StarterModels.Part)=
    DownloadAsset(part.downloadId,part.url,part.bytes,part.sha256,part.bytes*2)
