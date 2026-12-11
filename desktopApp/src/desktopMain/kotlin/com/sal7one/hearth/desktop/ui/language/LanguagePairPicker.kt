package com.sal7one.hearth.desktop.ui.language

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sal7one.hearth.desktop.ui.components.*
import com.sal7one.hearth.desktop.ui.icons.HearthIcons
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.core.registry.LanguageBrowseOrder

/** One persistent favorite list across all desktop language pickers and resource pages. */
internal object DesktopLanguageFavorites{
    private val store=java.util.prefs.Preferences.userRoot().node("com/sal7one/hearth/language-browser")
    var codes by mutableStateOf(store.get("starred","").split(',').filter{it.isNotBlank()}.toSet())
        private set
    fun toggle(code:String){
        codes=if(code in codes)codes-code else codes+code
        store.put("starred",codes.sorted().joinToString(","))
    }
}
@Composable
internal fun DesktopLanguageStar(code:String){
    if(code in setOf("auto","model"))return
    TextButton(onClick={DesktopLanguageFavorites.toggle(code)},modifier=Modifier.width(44.dp),
        contentPadding=PaddingValues(0.dp)){
        Text(if(code in DesktopLanguageFavorites.codes)"★" else "☆",
            modifier=Modifier.semantics{contentDescription=if(code in DesktopLanguageFavorites.codes)"Remove favorite" else "Favorite language"},
            color=if(code in DesktopLanguageFavorites.codes)HearthTheme.colors.accent else HearthTheme.colors.muted)
    }
}
/** Searchable real language choices, shared by live and typed input without separate settings. */
@Composable
internal fun LanguagePairPicker(state: PipelineLanguageState, onSource: (String) -> Unit, onTarget: (String) -> Unit,
    onSwap: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, compact: Boolean = false) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        LanguagePicker("Source", state.source, state.sources, onSource, enabled, compact)
        HearthButton("", onSwap, tone = ButtonTone.Ghost, size = ButtonSize.Small, icon = HearthIcons.Swap,
            enabled = enabled && state.canSwap)
        LanguagePicker("Output", state.target, state.targets, onTarget, enabled, compact)
    }
}

@Composable
internal fun LanguagePicker(title: String, value: String, options: List<LanguageOption>, onSelect: (String) -> Unit, enabled: Boolean = true, compact: Boolean = false, onResources:(()->Unit)?=null,onLanguageDetails:((String)->Unit)?=null) {
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    Box {
        val label = if (!compact) languageLabel(value) else if (value == "auto") "Detect" else value.uppercase(java.util.Locale.ROOT)
        HearthButton(label, { query = ""; expanded = true },
            modifier = Modifier.semantics { contentDescription = "$title language: ${languageLabel(value)}" }, tone = ButtonTone.Secondary,
            size = ButtonSize.Small, icon = HearthIcons.ChevronDown, iconAfter = true, enabled = enabled && options.isNotEmpty())
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.widthIn(min = 230.dp, max = 340.dp).heightIn(max = 400.dp)) {
            if (options.size > 10) {
                OutlinedTextField(query, { query = it }, placeholder = { Text("Search languages") }, singleLine = true,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp).width(250.dp))
            }
            if(onResources!=null && onLanguageDetails==null)DropdownMenuItem(text={Text("Language resources",style=HearthType.small)},onClick={expanded=false;onResources()})
            val starred=DesktopLanguageFavorites.codes
            val visible=LanguageBrowseOrder.sorted(options.filter { query.isBlank() || it.label.contains(query, true) || it.code.contains(query, true) ||
                java.util.Locale.forLanguageTag(it.code).getDisplayName(java.util.Locale.forLanguageTag(it.code)).contains(query,true) },starred,{it.code},{it.label})
            visible.forEachIndexed { index,option ->
                val group=LanguageBrowseOrder.group(option.code,starred)
                if(group!=0 && (index==0 || LanguageBrowseOrder.group(visible[index-1].code,starred)!=group))
                    Text(when(group){1->"Favorites";2->"Widely spoken";else->"Other languages"},Modifier.padding(12.dp,6.dp),style=HearthType.small,color=HearthTheme.colors.muted)
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                    DropdownMenuItem(text = { Text(option.label, style = HearthType.small,
                        color = if (option.code == value) HearthTheme.colors.accent else HearthTheme.colors.text) },
                        onClick = { expanded = false; onSelect(option.code) },modifier=Modifier.weight(1f))
                    DesktopLanguageStar(option.code)
                    if(onLanguageDetails!=null && option.code !in setOf("auto","model"))TextButton(onClick={expanded=false;onLanguageDetails(option.code)},contentPadding=PaddingValues(0.dp),modifier=Modifier.width(44.dp).semantics{contentDescription="Models for ${option.label}"}){Text("›")}
                }
            }
        }
    }
}
