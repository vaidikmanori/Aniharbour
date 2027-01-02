package io.github.bl1eaker.aniworld.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bl1eaker.aniworld.POSTER_CACHE_MIB
import io.github.bl1eaker.aniworld.PosterCache
import io.github.bl1eaker.aniworld.SubtitleMode
import io.github.bl1eaker.aniworld.SubtitleSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
internal fun SettingsScreen(
    parallel: Boolean,
    setParallel: (Boolean) -> Unit,
    unifiedSearch: Boolean,
    setUnifiedSearch: (Boolean) -> Unit,
    posterCache: PosterCache,
    subtitleSettings: SubtitleSettings,
    setSubtitleSettings: (SubtitleSettings) -> Unit,
) {
    Column(
        Modifier.widthIn(max = 600.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Browse", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
            SettingSwitch("Unified search", "Search AniWorld, AniLight and Miruro together. Each result shows its source.",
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
        Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SubtitleOptions(subtitleSettings, setSubtitleSettings)
                if (subtitleSettings.mode == SubtitleMode.BURN_IN) {
                    HorizontalDivider()
                    SubtitleStyleEditor(subtitleSettings, setSubtitleSettings)
                }
            }
        }
        Text("Storage", style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
        PosterCacheSettings(posterCache)
    }
}

@Composable
private fun PosterCacheSettings(cache: PosterCache) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(true) }
    var usage by remember { mutableStateOf("Checking storage…") }
    suspend fun refresh(clear: Boolean) {
        busy = true
        usage = try {
            if (clear) cache.clear()
            val mib = cache.size() / (1024.0 * 1024)
            val used = when {
                mib == 0.0 -> "0"
                mib < 0.1 -> "<0.1"
                else -> "%.1f".format(mib)
            }
            "$used of $POSTER_CACHE_MIB MiB on disk"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Could not access the poster cache. Try again."
        } finally {
            busy = false
        }
    }
    LaunchedEffect(cache) { refresh(clear = false) }
    Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Poster cache", style = MaterialTheme.typography.titleMedium)
            Text(usage, style = MaterialTheme.typography.bodyMedium)
            Text("Clearing posters keeps your saved videos and downloads.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(enabled = !busy, onClick = { scope.launch { refresh(clear = true) } }) {
                Text("Clear poster cache")
            }
        }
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
