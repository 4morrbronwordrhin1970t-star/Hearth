package com.sal7one.transiber.platform.android.storage.translation

import android.content.Context
import com.sal7one.transiber.platform.android.storage.UserPreferences
import kotlinx.coroutines.flow.map

/** Render persisted choices directly: screen restoration must never write an old pair back. */
internal data class TypedTranslationPreferences(
    val source: String = "en",
    val target: String = "ar",
    val automatic: Boolean = true,
    val models:Map<String,String> = emptyMap(),
    val autoRead:Boolean=false,
    val saveHistory:Boolean=true,
    val inputLimit:Int=com.sal7one.hearth.core.workspace.WorkspaceInput.LIMIT,
) {
    fun model(capability:String,language:String,other:String=""):String? =
        models[com.sal7one.hearth.core.workspace.workspaceModelKey(capability,language,other)]
    companion object {
        fun from(values: Map<String, *>): TypedTranslationPreferences = TypedTranslationPreferences(
            source = values["source"] as? String ?: "en",
            target = values["target"] as? String ?: "ar",
            automatic = values["automatic"] as? Boolean ?: true,
            models=values.filterKeys{it.startsWith("workspace-model-")}.mapNotNull{(k,v)->(v as? String)?.takeIf{it.isNotBlank()}?.let{k to it}}.toMap(),
            autoRead=values["auto-read"] as? Boolean ?: false,
            saveHistory=values["save-history"] as? Boolean ?: true,
            inputLimit=(values["input-limit"] as? Int ?: 3000).coerceIn(3000,12000),
        )
    }
}

internal object TypedTranslationSettings {
    private const val STORE = "typed-translation"
    private fun preferences(context: Context) = UserPreferences.store(context, STORE)
    fun current(context: Context) = TypedTranslationPreferences.from(preferences(context).all)
    fun values(context: Context) = UserPreferences.values(context, STORE).map { TypedTranslationPreferences.from(it) }

    // Every language gesture writes one pair in a single snapshot. Other saved
    // choices, including automatic mode, remain independent of that gesture.
    fun pair(context: Context, source: String, target: String) {
        preferences(context).edit().putString("source", source).putString("target", target).apply()
    }
    fun source(context: Context, source: String) { pair(context, source, current(context).target) }
    fun target(context: Context, target: String) { pair(context, current(context).source, target) }
    fun swap(context: Context) { current(context).let { pair(context, it.target, it.source) } }
    fun model(context:Context,capability:String,language:String,other:String="",id:String?) {
        val key=com.sal7one.hearth.core.workspace.workspaceModelKey(capability,language,other)
        preferences(context).edit().apply{if(id==null)remove(key)else putString(key,id)}.apply()
    }
    fun initializeDefaults(context:Context){
        val p=preferences(context)
        if(p.contains("source") || p.contains("target"))return
        val device=android.content.res.Resources.getSystem().configuration.locales
        val supported=com.sal7one.common_jni.translation.IndexTranslationLanguages.names.keys+com.sal7one.common_jni.language.LanguageCatalog.whisperCodes
        fun code(locale:java.util.Locale):String?=listOf(locale.toLanguageTag(),locale.language).firstOrNull{it in supported}
        val main=(0 until device.size()).mapNotNull{code(device[it])}.firstOrNull() ?: "en"
        val second=(0 until device.size()).mapNotNull{code(device[it])}.firstOrNull{it!=main}
        pair(context,"en",if(main!="en")main else second ?: "ar")
    }
    fun autoRead(context:Context,enabled:Boolean){preferences(context).edit().putBoolean("auto-read",enabled).apply()}
    fun saveHistory(context:Context,enabled:Boolean){preferences(context).edit().putBoolean("save-history",enabled).apply()}
    fun inputLimit(context:Context,value:Int){preferences(context).edit().putInt("input-limit",value.coerceIn(3000,12000)).apply()}
    fun automatic(context: Context, enabled: Boolean) {
        preferences(context).edit().putBoolean("automatic", enabled).apply()
    }
}

/** A share action can choose how that input is processed without changing the user's preference. */
internal enum class TypedInputOrigin { TYPED, SHARED_MANUAL, SHARED_IMMEDIATE;
    fun automatic(saved: Boolean): Boolean = when (this) {
        TYPED -> saved
        SHARED_MANUAL -> false
        SHARED_IMMEDIATE -> true
    }
    fun edited(text: String): TypedInputOrigin = if (text.isBlank()) TYPED else this
    companion object {
        fun shared(immediate: Boolean) = if (immediate) SHARED_IMMEDIATE else SHARED_MANUAL
    }
}
