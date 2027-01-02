package io.github.bl1eaker.aniworld.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.bl1eaker.aniworld.R

@Composable
internal fun WelcomePanel(active: Int, saved: Int, onDownload: () -> Unit, onLibrary: () -> Unit) {
    Image(painterResource(R.drawable.twilight), null,
        Modifier.fillMaxWidth().aspectRatio(2f).clip(panelShape), contentScale = ContentScale.Crop)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.welcome_title, stringResource(R.string.app_name)),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold)
        Text("Browse AniWorld or try AniLight and Miruro (experimental). Save episodes or a whole season to watch offline.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    DestinationCard("Downloader",
        if (active > 0) "$active in the download queue" else "Search by title or paste a video link",
        Icons.Default.Search,
        onDownload, MaterialTheme.colorScheme.primaryContainer)
    DestinationCard("Library",
        when (saved) {
            0 -> "Play and manage saved videos"
            1 -> "1 saved video"
            else -> "$saved saved videos"
        }, Icons.AutoMirrored.Filled.List,
        onLibrary, MaterialTheme.colorScheme.surface)
}

@Composable
private fun DestinationCard(title: String, description: String, icon: ImageVector,
    onClick: () -> Unit, color: androidx.compose.ui.graphics.Color) {
    Surface(onClick = onClick, color = color, shape = panelShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SectionTitle(title, icon)
            Text(description, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
