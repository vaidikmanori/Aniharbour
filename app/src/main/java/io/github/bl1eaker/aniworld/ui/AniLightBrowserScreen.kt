package io.github.bl1eaker.aniworld.ui

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

@Composable
internal fun AniLightBrowserScreen(
    title: String, browser: WebView?, notice: String, loading: Boolean, close: () -> Unit,
) {
    BackHandler {
        if (browser != null && browser.canGoBack()) browser.goBack() else close()
    }
    Surface(Modifier.fillMaxSize()) {
        Column(Modifier.safeDrawingPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = close) { Icon(Icons.Default.Close, "Close") }
                Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                    Text("anilight.live", style = MaterialTheme.typography.titleMedium)
                    Text(title, style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { browser?.reload() }, enabled = browser != null) {
                    Icon(Icons.Default.Refresh, "Reload")
                }
            }
            if (notice.isNotBlank()) {
                Text(notice, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
            }
            Box(Modifier.fillMaxWidth().weight(1f)) {
                if (browser != null) AndroidView(factory = { browser }, modifier = Modifier.fillMaxSize())
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}
