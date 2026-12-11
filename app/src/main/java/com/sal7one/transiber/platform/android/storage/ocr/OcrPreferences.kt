package com.sal7one.transiber.platform.android.storage.ocr

import com.sal7one.transiber.features.ocr.OcrSelection

import android.content.Context
import android.content.SharedPreferences
import com.sal7one.transiber.platform.android.runtime.ByokPolicy

/** One observable choice shared by Camera, reading setup and the reading service. */
internal class OcrPreferences(context: Context, workspace:Boolean=false) {
    private val prefs = com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, if(workspace)"workspace-camera" else "camera-translate")
    fun read(): OcrSelection = OcrSelection(
        profileId=prefs.getString("profile","latin")!!,
        source=prefs.getString("source","en")!!, target=prefs.getString("target","ar")!!,
        providerId=if(ByokPolicy.FEATURE_BYOK) prefs.getString("provider","local")!! else "local",
        translate=prefs.getBoolean("translate",true),
        localModelId=prefs.getString("local-model",null)?.trim()?.takeIf {it.isNotEmpty()},
        legacyMangaPinned=prefs.getBoolean("legacy-manga-bubbles",false),
    )
    fun update(change: (OcrSelection) -> OcrSelection) {
        val next=change(read())
        prefs.edit().putString("profile",next.profileId).putString("source",next.source)
            .putString("target",next.target).putString("provider",next.providerId)
            .putBoolean("translate",next.translate).putString("local-model",next.localModelId)
            .putBoolean("legacy-manga-bubbles",next.legacyMangaPinned).apply()
    }
    fun observe(onChange: () -> Unit): () -> Unit {
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,_ -> onChange() }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
}
