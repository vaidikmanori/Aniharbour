package io.github.bl1eaker.aniworld.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun SettingsScreen(
    parallel: Boolean,
    setParallel: (Boolean) -> Unit,
    unifiedSearch: Boolean,
    setUnifiedSearch: (Boolean) -> Unit,
) {
    Column(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Browse", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
            SettingSwitch("Unified search", "Search AniWorld and AniLight together. Each result shows its source.",
                unifiedSearch, setUnifiedSearch)
        }
        Text("Downloads", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
            Column {
                SettingSwitch("Parallel downloads",
                    if (parallel) "Up to two videos at once" else "One video at a time", parallel, setParallel)
                HorizontalDivider(Modifier.padding(horizontal = 20.dp))
                Text("Turning this on starts a second waiting video when available. Turning it off lets active videos finish.",
                    Modifier.padding(20.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("Two downloads can use more bandwidth, battery and temporary storage.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingSwitch(title: String, description: String, checked: Boolean, setChecked: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch,
            onValueChange = setChecked).padding(20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
