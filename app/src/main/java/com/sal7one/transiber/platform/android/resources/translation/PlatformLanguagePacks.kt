package com.sal7one.transiber.platform.android.resources.translation

import com.sal7one.transiber.platform.android.engines.translation.PlatformTranslation

/** Model-pack availability and explicit installation; inference belongs to the adapter. */
internal object PlatformLanguagePacks {
    val available get() = PlatformTranslation.available
    val languages get() = PlatformTranslation.languages
    val revision get() = PlatformTranslation.revision
    suspend fun installed() = PlatformTranslation.installed()
    suspend fun download(code: String, wifiOnly: Boolean = true) = PlatformTranslation.download(code,wifiOnly)
    suspend fun downloadPair(source: String,target: String,wifiOnly: Boolean = true) = PlatformTranslation.downloadPair(source,target,wifiOnly)
    suspend fun remove(code: String) = PlatformTranslation.remove(code)
}
