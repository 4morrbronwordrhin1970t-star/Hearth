package com.sal7one.transiber.platform.android.resources

import com.sal7one.hearth.core.registry.LanguageResourceCatalog as Shared
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAsset

/** Android transport binding; all identities, byte counts and pins live in hearth-core. */
internal object LanguageResourceCatalog {
    val packs get()=Shared.packs
    fun find(id:String)=Shared.find(id)
}
internal val Shared.Pack.asset get()=if(downloadable)DownloadAsset(id,url,bytes,sha256,installedBytes)else null
