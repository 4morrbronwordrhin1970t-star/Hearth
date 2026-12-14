package com.sal7one.transiber.ui.workspace

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.sal7one.transiber.ui.workspace.camera.CameraCaptureState
import com.sal7one.transiber.features.conversation.ConversationController

/** Activity tasks survive configuration changes. A screen owns only its presentation. */
internal class ProductFlowOwners(app:Application):AndroidViewModel(app){
    val files by lazy { WorkspaceFileTaskOwner(app) }
    val camera by lazy { CameraCaptureState(app) }
    val sharedCamera by lazy { CameraCaptureState(app) }
    private val translationOwner=lazy {
        com.sal7one.transiber.features.workspace.TypedTranslationController(app,languageWorkspace=true)
            .also{it.setEnrichmentActive(false)}
    }
    val translation get()=translationOwner.value
    private var currentConversation:ConversationController?=null
    private var currentKey:Int?=null
    fun conversation(key:Int,pair:Pair<String,String>?):ConversationController {
        if(key!=currentKey || currentConversation==null){
            currentConversation?.close()
            currentConversation=ConversationController(getApplication<Application>(),pair)
            currentKey=key
        }
        return checkNotNull(currentConversation)
    }
    fun closeConversation(){currentConversation?.close();currentConversation=null;currentKey=null}
    override fun onCleared(){if(translationOwner.isInitialized())translationOwner.value.close();closeConversation();files.close();camera.close();sharedCamera.close();super.onCleared()}
}
