package com.sal7one.transiber.platform.android.registry.translation


import com.sal7one.transiber.platform.android.registry.TranslationOptions

import com.sal7one.transiber.platform.android.resources.translation.MarianPackage


import android.content.Context
import com.sal7one.common_jni.marian.MarianTranslationSession
import com.sal7one.common_jni.speech.TranslationDirection
import com.sal7one.common_jni.translation.CancellableTextTranslator
import com.sal7one.transiber.platform.android.resources.downloads.DownloadAccess

/** Explicit two-model routes. A pivot is never inferred from a model's language count. */
internal object MarianCascade {
    data class Route(val id: String, val first: MarianPackage.Pair, val second: MarianPackage.Pair) {
        val source: String get() = first.source
        val target: String get() = second.target
        val downloadBytes: Long get() = first.downloadBytes + second.downloadBytes
        init { require(first.target == second.source && source != target) }
    }

    val routes: List<Route> = MarianPackage.pairs.filter { it.target == "en" }.flatMap { first ->
        MarianPackage.pairs.filter { it.source == "en" && it.target != first.source }.map { second ->
            Route("marian-${first.source}-${second.target}-via-en", first, second)
        }
    }
    fun find(id: String): Route? = routes.firstOrNull { it.id == id }
    fun installed(context: Context, route: Route): Boolean =
        MarianPackage.installed(context, route.first) != null && MarianPackage.installed(context, route.second) != null
    fun enqueue(context: Context, downloads: DownloadAccess, route: Route) {
        MarianPackage.enqueue(context, downloads, route.first)
        MarianPackage.enqueue(context, downloads, route.second)
    }
}
