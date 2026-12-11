package com.sal7one.transiber.platform.android.resources.recognition

import com.sal7one.transiber.platform.android.resources.recognition.SpeechComponentGroup

import com.sal7one.common_jni.speech.SpeechModelPackage
import com.sal7one.transiber.platform.android.resources.recognition.LocalSpeechModel
import com.sal7one.transiber.platform.android.resources.SetupModelVerifier
import org.json.JSONObject
import java.io.File


internal object SpeechComponentVerification {
    private val verifier=SetupModelVerifier()
    fun matches(model: LocalSpeechModel, source: SpeechComponentGroup, fullIntegrity: Boolean = false): Boolean {
        if (model.profile != source.profile) return false
        val verified = verifier.speech(model.root, fullIntegrity)
        if (verified.profile != source.profile) return false
        val roles = JSONObject(File(model.root, SpeechModelPackage.MANIFEST).readText()).getJSONObject("roles")
        return source.parts.all { part ->
            val file = File(model.root, roles.getString(part.role))
            file.length() == part.bytes && verifier.inspect(file, force = fullIntegrity).digest.hex == part.sha256
        }
    }

}
