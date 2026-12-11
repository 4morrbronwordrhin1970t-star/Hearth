package com.sal7one.transiber.ui.i18n

import com.sal7one.transiber.platform.android.localization.AppLocale
import com.sal7one.transiber.platform.android.localization.label
import com.sal7one.transiber.ui.i18n.label
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.R

@Composable
internal fun AppLanguageSettings() {
    val text = rememberUiText()
    val revision by AppLocale.revision.collectAsState()
    val selected = remember(revision, text) { AppLocale.selected().substringBefore('-') }
    val choices=listOf("" to R.string.follow_phone, "en" to R.string.locale_en,
        "ar" to R.string.locale_ar, "zh" to R.string.locale_zh)
    var open by remember { mutableStateOf(false) }
    com.sal7one.transiber.ui.settings.SettingsLink(text(R.string.app_language),
        text(choices.firstOrNull { it.first==selected }?.second ?: R.string.follow_phone)) { open=true }
    if(open) AlertDialog(onDismissRequest={open=false},title={Text(text(R.string.app_language))},
        text={Column {
            choices.forEach { (code,label) ->
                Row(Modifier.fillMaxWidth().heightIn(min=48.dp)
                    .selectable(selected==code,role=Role.RadioButton){open=false;AppLocale.select(code)},
                    verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                    RadioButton(selected==code,onClick=null)
                    Text(text(label),Modifier.padding(start=8.dp))
                }
            }
        }},confirmButton={TextButton(onClick={open=false}){Text(text(R.string.ui_close_bbfa7))}})
}
