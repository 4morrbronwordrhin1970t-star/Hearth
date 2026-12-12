package com.sal7one.hearth.desktop.ui.screens.translate

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.core.tasks.DocumentTranslationOptions
import com.sal7one.hearth.core.tasks.TranslationStyle

@Composable
internal fun DocumentPreferencesDialog(style:TranslationStyle,glossary:String,onClose:()->Unit,onApply:(TranslationStyle,String)->Unit){
    var selected by remember{mutableStateOf(style)}
    var terms by remember{mutableStateOf(glossary)}
    var issue by remember{mutableStateOf<String?>(null)}
    AlertDialog(onDismissRequest=onClose,title={Text("Document preferences")},
        text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Style and glossary are supported on direct HY-MT2 routes.")
            for(option in TranslationStyle.entries)Row(verticalAlignment=Alignment.CenterVertically){
                RadioButton(selected==option,{selected=option})
                Text(option.name.lowercase().replaceFirstChar{it.uppercase()})
            }
            OutlinedTextField(value=terms,onValueChange={if(it.length<=1600)terms=it},modifier=Modifier.fillMaxWidth(),
                label={Text("Glossary: source=translation per line")},minLines=3,maxLines=5)
            issue?.let{Text(it,color=MaterialTheme.colorScheme.error)}
        }},confirmButton={TextButton(onClick={
            try{DocumentTranslationOptions.parse(selected,terms);onApply(selected,terms)}
            catch(e:IllegalArgumentException){issue=e.message}
        }){Text("Apply")}},dismissButton={TextButton(onClick=onClose){Text("Cancel")}})
}
