package com.sal7one.hearth.desktop.ui.screens.models

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sal7one.hearth.desktop.ui.DesktopScreen
import com.sal7one.hearth.desktop.ui.components.Banner
import com.sal7one.hearth.desktop.ui.components.BannerTone
import com.sal7one.hearth.desktop.ui.components.ButtonSize
import com.sal7one.hearth.desktop.ui.components.ButtonTone
import com.sal7one.hearth.desktop.ui.components.HearthButton
import com.sal7one.hearth.desktop.ui.components.PageHeader
import com.sal7one.hearth.desktop.ui.icons.HearthIcons
import com.sal7one.hearth.desktop.ui.shell.PageScaffold
import com.sal7one.hearth.desktop.ui.theme.HearthTheme
import com.sal7one.hearth.desktop.ui.theme.HearthType
import com.sal7one.hearth.desktop.ui.theme.Space

/**
 * The library. One list per stage, a filter row, and a side column that explains
 * verification. Installing and activating are separate actions on purpose.
 */
@Composable
internal fun ModelsScreen(
    state: ModelsState,
    actions: ModelsActions,
    current: DesktopScreen = DesktopScreen.MODELS,
    modifier: Modifier = Modifier,
    recommended: @Composable () -> Unit = {},
    nativeProviders: suspend () -> List<com.sal7one.hearth.core.modules.OfflineProviderBinding<java.nio.file.Path>> = { emptyList() },
    languageLibrary:(@Composable ()->Unit)?=null,
) {
    val colors = HearthTheme.colors
    var extensions by remember { mutableStateOf(false) }
    var byLanguage by remember {mutableStateOf(languageLibrary!=null)}
    if (extensions) OfflineExtensionsDialog(nativeProviders) { extensions = false }
    PageScaffold(modifier, bottom = 40) {
        PageHeader(
            eyebrow = ModelsCopy.EYEBROW,
            title = ModelsCopy.TITLE,
            lede = ModelsCopy.LEDE,
            actions = {
                HearthButton(text = "Offline tasks & extensions", onClick = { extensions = true }, tone = ButtonTone.Secondary, size = ButtonSize.Small)
                HearthButton(
                    text = if (actions.importingModule) "Verifying module…" else "Import local module",
                    onClick = actions.onImportModule,
                    tone = ButtonTone.Secondary,
                    size = ButtonSize.Small,
                    enabled = !actions.importingModule,
                )
                HearthButton(
                    text = if (state.refreshing) ModelsCopy.REFRESHING else ModelsCopy.REFRESH,
                    onClick = actions.onRefresh,
                    tone = ButtonTone.Secondary,
                    size = ButtonSize.Small,
                    icon = HearthIcons.Check,
                    enabled = !state.refreshing,
                )
            },
        )

        ModelsSubnav(current = current, onNavigate = actions.onNavigate)
        recommended()
        if(languageLibrary!=null)Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
            HearthButton("By language",{byLanguage=true},tone=if(byLanguage)ButtonTone.Primary else ButtonTone.Ghost)
            HearthButton("By model",{byLanguage=false},tone=if(!byLanguage)ButtonTone.Primary else ButtonTone.Ghost)
            HearthButton("Downloads",{actions.onNavigate(DesktopScreen.DOWNLOADS)},tone=ButtonTone.Secondary)
        }
        Spacer(Modifier.height(12.dp))
        if(byLanguage&&languageLibrary!=null)languageLibrary()
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                ModelsToolbar(
                    filter = state.filter,
                    onSearch = actions.onSearch,
                    onStage = actions.onFilterStage,
                    onReading = actions.onFilterReading,
                    onToggleInstalled = actions.onToggleInstalledOnly,
                    onToggleMeasured = actions.onToggleMeasuredOnly,
                    onHardware = actions.onFilterHardware,
                    onReset = actions.onResetFilters,
                )

                Text("${state.groups.sumOf { it.rows.size }} of ${state.totalCount} models",
                    style = HearthType.small, color = colors.muted)
                state.transfers.forEach { transfer -> TransferCard(transfer) }

                if (state.isEmpty) {
                    Banner(
                        text = if (state.isEmptyBecauseOfFilter) ModelsCopy.EMPTY else "The catalog is empty.",
                        tone = BannerTone.Neutral,
                    )
                    Spacer(Modifier.height(2.dp))
                }

                state.groups.filter { it.rows.isNotEmpty() }.forEach { group ->
                    ModelGroupCard(group = group, onAction = actions.onAction, onImport = actions.onImport,
                        importEnabled = true)
                }
            }
            ModelsSidebar(
                state = state,
                onOpenFolder = actions.onOpenFolder,
                onOpenDownloads = { actions.onNavigate(DesktopScreen.DOWNLOADS) },
                modifier = Modifier.width(Space.sideColumn),
            )
        }
    }
}

/** Visible progress for a real transfer: model name, bytes, and what is happening. */
@Composable
private fun TransferCard(transfer: TransferView) {
    val colors = HearthTheme.colors
    Column {
        Text(
            transfer.modelName,
            style = HearthType.rowTitle,
            color = colors.text,
        )
        Spacer(Modifier.height(6.dp))
        com.sal7one.hearth.desktop.ui.components.Meter(fraction = transfer.fraction)
        Spacer(Modifier.height(6.dp))
        Text(transfer.detail, style = HearthType.small, color = colors.muted)
    }
}
