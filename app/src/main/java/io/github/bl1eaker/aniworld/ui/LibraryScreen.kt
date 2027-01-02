package io.github.bl1eaker.aniworld.ui

import io.github.bl1eaker.aniworld.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri

@Composable
internal fun CompletedLibrary(
    entries: List<DownloadEntry>, recovery: RecoveryState,
    open: (Uri) -> Unit, share: (Uri) -> Unit, delete: (String) -> Unit,
    chooseFolder: () -> Unit, refreshFolder: () -> Unit,
    loadThumbnail: suspend (Uri) -> android.graphics.Bitmap?,
) {
    val sortOptions = listOf("Newest first", "Oldest first", "Name A–Z", "Name Z–A")
    var sortIndex by rememberSaveable { mutableIntStateOf(0) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadEntry?>(null) }
    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete saved video?") },
            text = { Text("${entry.fileName ?: entry.label} will be removed from its folder.") },
            confirmButton = {
                TextButton(onClick = { delete(entry.id); pendingDelete = null }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Keep") }
            },
        )
    }
    val byName = entries.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) {
        it.fileName ?: it.label
    })
    val sorted = when (sortIndex) {
        1 -> entries
        2 -> byName
        3 -> byName.asReversed()
        else -> entries.asReversed()
    }
    LazyColumn(
        Modifier.widthIn(max = 600.dp).fillMaxSize(), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Saved videos (${entries.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        Box {
                            TextButton(onClick = { sortMenuOpen = true }) {
                                Text("Sort: ${sortOptions[sortIndex]} ▾")
                            }
                            DropdownMenu(expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false }) {
                                sortOptions.forEachIndexed { index, option ->
                                    DropdownMenuItem(
                                        text = { Text("${if (sortIndex == index) "✓ " else ""}$option") },
                                        onClick = { sortIndex = index; sortMenuOpen = false },
                                    )
                                }
                            }
                        }
                    }
                    TextButton(onClick = if (recovery.connected) refreshFolder else chooseFolder,
                        enabled = !recovery.busy) {
                        Text(if (recovery.connected) "Refresh folder" else "Find existing videos")
                    }
                    if (!recovery.connected) Text("Select the Movies/AniWorld folder to restore videos after reinstalling.",
                        style = MaterialTheme.typography.bodySmall)
                    if (recovery.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    if (recovery.message.isNotBlank()) Text(recovery.message,
                        color = if (recovery.error) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (entries.isEmpty() && !recovery.busy) Text("Completed downloads will appear here.")
                }
            }
        }
        items(sorted, key = { it.id }) { entry ->
            Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
                val uri = entry.savedUri?.toUri()
                if (uri != null) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            VideoThumbnail(uri, loadThumbnail)
                            Column(Modifier.weight(1f)) {
                                Text(entry.fileName ?: entry.label, style = MaterialTheme.typography.titleSmall)
                                EpisodeLanguage.entries.find { it.siteId == entry.languageId }?.let {
                                    Text(if (entry.isMiruro) "Miruro · ${entry.subtitleLabel}"
                                        else if (entry.isAniLight) "AniLight · ${it.label}" else it.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { open(uri) }) { Text("Open") }
                            TextButton(onClick = { share(uri) }) { Text("Send") }
                            TextButton(onClick = { pendingDelete = entry }) { Text("Delete") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VideoThumbnail(uri: Uri, loader: suspend (Uri) -> android.graphics.Bitmap?) {
    val thumbnail by produceState<android.graphics.Bitmap?>(null, uri, loader) {
        value = loader(uri)
    }
    val modifier = Modifier.size(width = 112.dp, height = 64.dp)
        .clip(RoundedCornerShape(10.dp))
    val image = thumbnail
    if (image != null) {
        Image(image.asImageBitmap(), contentDescription = null,
            modifier = modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier.background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Default.PlayArrow, contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
