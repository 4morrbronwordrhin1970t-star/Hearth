package com.sal7one.hearth.desktop.ui.screens.translate

internal class TranslateActions(
    val onTranslate: (String) -> Unit = {},
    val onSwapLanguages: () -> Unit = {},
    val onOpenVoice: () -> Unit = {},
    val onSourceLanguage: (String) -> Unit = {},
    val onTargetLanguage: (String) -> Unit = {},
    val onOpenSetup: () -> Unit = {},
    val onOpenCaptions: () -> Unit = {},
    val onCopy: (Int,String)->Unit = {_,_->},
    val onSpeak: (Int)->Unit = {},
    val onRead: (Int,String)->Unit = {_,_->},
    val onImport: (Int)->Unit = {},
    val onCamera:(Int)->Unit = {},
    val onReading: ()->Unit = {},
    val onStop: ()->Unit = {},
    val onCancel: ()->Unit = {},
    val onAutomatic: (Boolean)->Unit = {},
    val onLanguageResources:(Int,String)->Unit = {_,_->},
    val onConversation:()->Unit = {},
    val onFlip:()->Unit = {},

)
