package com.sal7one.transiber.platform.android.storage.voice

import com.sal7one.transiber.platform.android.registry.speech.LocalVoiceFamilies
import com.sal7one.transiber.platform.android.protocols.speech.RemoteVoiceConnection
import com.sal7one.transiber.platform.android.protocols.speech.RemoteVoiceProtocol
import com.sal7one.transiber.platform.android.registry.speech.VoiceSelection
import com.sal7one.transiber.platform.android.runtime.MingLocalFeature

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.sal7one.hearth.tts.ming.MingCatalog
import com.sal7one.transiber.platform.android.runtime.ByokPolicy
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal object VoiceSettings {
    fun prefs(context: Context)=com.sal7one.transiber.platform.android.storage.UserPreferences.store(context, "voice-output")
    fun choice(context: Context): VoiceChoice = prefs(context).let {p ->
        val savedFamily = p.getString("local-family","supertonic").orEmpty().takeIf {it in LocalVoiceFamilies.ids} ?: "supertonic"
        // A deliberately disabled experimental engine must not remain the saved selection, and
        // its voice must not leak into Supertonic when the family falls back.
        val family = if(savedFamily == MingCatalog.FAMILY && !MingLocalFeature.enabled(context)) "supertonic" else savedFamily
        val voice = if(savedFamily != family) familyVoice(context, family) else p.getString("voice","F1").orEmpty()
        VoiceChoice(
            p.getString("backend","system").orEmpty().let {if(it=="remote" && !ByokPolicy.FEATURE_BYOK)"system" else it},
            voice,p.getFloat("rate",1f).coerceIn(.5f,2f),p.getInt("steps",5).coerceIn(2,12),family)}
    private fun languageKey(language:String)=java.util.Locale.forLanguageTag(language.replace('_','-')).toLanguageTag().lowercase(java.util.Locale.ROOT)
    fun choiceForLanguage(context:Context,language:String):VoiceChoice {
        val key="language-voice-${languageKey(language)}"
        val p=prefs(context)
        val global=choice(context)
        val default=global.copy(rate=p.getFloat("$key.rate",global.rate).coerceIn(.5f,2f))
        val backend=p.getString("$key.backend",null)
        if(backend=="system")return default.copy(backend="system")
        if(backend=="supertonic"){
            val family=p.getString("$key.family",null)
            val voice=p.getString("$key.voice",null)
            if(family!=null && voice!=null && java.util.Locale.forLanguageTag(language).language in LocalVoiceFamilies.languages(family)
                && voice in LocalVoiceFamilies.voices(family) && LocalVoiceFamilies.available(context,family))
                return default.copy(backend="supertonic",family=family,voice=voice)
            // Keep the saved selection for later repair; do not send text to a different provider.
            error("The selected voice for $language is unavailable. Choose a voice in the language's settings.")
        }
        if(default.backend!="supertonic" || java.util.Locale.forLanguageTag(language).language in LocalVoiceFamilies.languages(default.family))return default
        // A global local voice for another language does not block this panel.
        return default.copy(backend="system")
    }
    fun saveForLanguage(context:Context,language:String,value:VoiceChoice) {
        require(value.backend=="system" || value.backend=="supertonic")
        if(value.backend=="supertonic"){
            require(java.util.Locale.forLanguageTag(language).language in LocalVoiceFamilies.languages(value.family))
            require(value.voice in LocalVoiceFamilies.voices(value.family))
        }
        val key="language-voice-${languageKey(language)}"
        prefs(context).edit().putString("$key.backend",value.backend)
            .putString("$key.family",value.family).putString("$key.voice",value.voice).apply()
    }
    fun saveLanguageRate(context:Context,language:String,rate:Float){
        prefs(context).edit().putFloat("language-voice-${languageKey(language)}.rate",rate.coerceIn(.5f,2f)).apply()
    }
    fun familyVoice(context: Context,family: String): String = prefs(context).getString("family-voice-$family",null)
        ?: when(family) { "magpie" -> "John"; "omnivoice" -> "auto"; "moss-nano" -> "Ava"; "chatterbox-v3" -> "default"; "oute" -> "EN-FEMALE-1-NEUTRAL"; MingCatalog.FAMILY -> "US_Emma"; else -> "F1" }
    fun localReady(context: Context, gender: VoiceGender = VoiceGender.ANY): Boolean {
        return LocalVoiceFamilies.ready(context, choice(context), gender)
    }
    fun customBackend(context: Context): String? = prefs(context).let { p ->
        VoiceSelection.customBackend(p.getString("backend","system").orEmpty(), p.getString("custom-backend",null), ByokPolicy.FEATURE_BYOK)
    }
    fun save(context: Context,value: VoiceChoice) {
        require(value.family in LocalVoiceFamilies.ids)
        require(value.backend in setOf("system","supertonic","remote"))
        check(value.backend!="remote" || ByokPolicy.FEATURE_BYOK)
        val p=prefs(context)
        val previous=choice(context)
        val custom=VoiceSelection.customBackend(value.backend, customBackend(context), ByokPolicy.FEATURE_BYOK)
        p.edit().apply {if(previous.family!=value.family)putString("family-voice-${previous.family}",previous.voice)}.putString("backend",value.backend).putString("custom-backend",custom)
            .putString("voice",value.voice).putString("family-voice-${value.family}",value.voice).putString("local-family",value.family).putFloat("rate",value.rate).putInt("steps",value.steps).apply()
    }
    fun remote(context: Context): RemoteVoiceConnection {
        check(ByokPolicy.FEATURE_BYOK){"Network voices are unavailable in the offline build"}
        val p=prefs(context)
        return RemoteVoiceConnection(p.getString("endpoint","").orEmpty(),readKey(context),RemoteVoiceProtocol.capabilities(p.getString("capabilities",null) ?: error("Check the voice server in Voice settings first")))
    }
    fun saveRemote(context: Context,endpoint: String,key: String?,capabilities: String){
        check(ByokPolicy.FEATURE_BYOK);RemoteVoiceProtocol.endpoint(endpoint);RemoteVoiceProtocol.capabilities(capabilities)
        val edit=prefs(context).edit().putString("endpoint",endpoint.trim()).putString("capabilities",capabilities)
        val scopedKey = key ?: if (RemoteVoiceProtocol.sameEndpoint(endpoint, prefs(context).getString("endpoint", "").orEmpty())) null else ""
        scopedKey?.let {if(it.isBlank())edit.remove("secret") else {val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,master());edit.putString("secret",Base64.encodeToString(cipher.iv,Base64.NO_WRAP)+":"+Base64.encodeToString(cipher.doFinal(it.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP))}}
        check(edit.commit()){"Could not save voice connection"}
    }
    fun hasKey(context: Context)=prefs(context).contains("secret")
    fun readKey(context: Context): String {
        check(ByokPolicy.FEATURE_BYOK)
        val saved=prefs(context).getString("secret",null) ?: return ""
        val pair=saved.split(':',limit=2);check(pair.size==2){"Invalid encrypted voice credential"}
        val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,master(),GCMParameterSpec(128,Base64.decode(pair[0],Base64.NO_WRAP)))
        return cipher.doFinal(Base64.decode(pair[1],Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }
    fun forget(context: Context){prefs(context).edit().remove("secret").remove("capabilities").remove("endpoint").remove("remote-voice").remove("custom-backend").putString("backend","system").apply()}
    private fun master(): SecretKey {
        val alias="hearth_voice_v1";val store=KeyStore.getInstance("AndroidKeyStore").apply {load(null)}
        (store.getKey(alias,null) as? SecretKey)?.let {return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()
    }
}

