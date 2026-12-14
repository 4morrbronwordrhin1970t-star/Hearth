package com.sal7one.transiber.ui.settings

import com.sal7one.transiber.platform.android.localization.label
import com.sal7one.transiber.ui.i18n.label
import com.sal7one.transiber.platform.android.localization.title
import com.sal7one.transiber.ui.i18n.title
import com.sal7one.transiber.platform.android.localization.uiText
import com.sal7one.transiber.ui.i18n.rememberUiText


import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sal7one.transiber.platform.android.runtime.ByokPolicy

/** Shared rhythm for settings only; model content and action groups stay together. */
internal object SettingsLayout {
    val pageInsets = 20.dp
    val sectionGap = 24.dp
    val cardGap = 16.dp
    val contentGap = 12.dp
    val cardPadding = 20.dp
    val maxContentWidth = 840.dp
    val touchTarget = 48.dp
}

@Composable
internal fun SettingsSection(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SettingsLayout.cardGap), content = content)
}

/** Paired selectors stack before their labels become narrow columns on phones. */
@Composable
internal fun SettingsFieldPair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 400.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(SettingsLayout.contentGap)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(SettingsLayout.contentGap)) {
            first(Modifier.weight(1f))
            second(Modifier.weight(1f))
        }
    }
}

/** A readable column on tablets, with the same saved scroll contract on phones. */
@Composable
internal fun SettingsPageContent(
    modifier: Modifier = Modifier,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().verticalScroll(scroll), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.widthIn(max = SettingsLayout.maxContentWidth).fillMaxWidth()
            .padding(horizontal = SettingsLayout.pageInsets, vertical = SettingsLayout.sectionGap),
            verticalArrangement = Arrangement.spacedBy(SettingsLayout.sectionGap), content = content)
    }
}

/** One scroll/state bucket per tab. No API keys are placed in saved state. */
@Composable
internal fun SettingsTabs(
    initialLocation: SettingsLocation = SettingsLocation.LOCAL,
    entryRevision: Int = 0,
    localAvailable: Boolean = true,
    content: @Composable ColumnScope.(SettingsLocation) -> Unit,
) {
    val uiText = rememberUiText()

    val locations = settingsLocations(ByokPolicy.FEATURE_BYOK, localAvailable)
    var state by rememberSaveable(stateSaver = listSaver(
        save = { value: SettingsTabState -> listOf(value.selected.ordinal, value.entry) },
        restore = { SettingsTabState(SettingsLocation.entries.getOrElse(it[0]) { SettingsLocation.LOCAL }, it[1]) },
    )) { mutableStateOf(SettingsTabState(initialLocation, -1)) }
    val entered = state.enter(initialLocation, entryRevision, ByokPolicy.FEATURE_BYOK, localAvailable)
    if (entered != state) state = entered
    val selected = entered.selected
    val pages = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        if (locations.size > 1) {
            TabRow(selectedTabIndex = locations.indexOf(selected)) {
                locations.forEach { location ->
                    Tab(selected = selected == location, onClick = { state = state.copy(selected = location) },
                        text = { Text(uiText.label(location)) }, modifier = Modifier.heightIn(min = 48.dp))
                }
            }
        }
        pages.SaveableStateProvider(selected.name) {
            SettingsPageContent(Modifier.weight(1f)) { content(selected) }
        }
    }
}

@Composable
internal fun SettingsHeading(title: String, detail: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        if(detail.isNotBlank())Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
internal fun SettingsLink(title: String, subtitle: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick=onClick).padding(horizontal=4.dp,vertical=8.dp),
            verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)){
                Text(title,style=MaterialTheme.typography.titleSmall)
                if(subtitle.isNotBlank())Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight,null,tint=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.45f))
    }
}
