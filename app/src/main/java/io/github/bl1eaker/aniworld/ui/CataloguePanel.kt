package io.github.bl1eaker.aniworld.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import io.github.bl1eaker.aniworld.*

internal fun LazyListScope.catalogue(
    browse: BrowseState,
    editQuery: (String) -> Unit,
    search: () -> Unit,
    openTitle: (CatalogueResult) -> Unit,
    openSeason: (AnimeSeason) -> Unit,
    openAniLight: () -> Unit,
    retryAniLight: () -> Unit,
    backToResults: () -> Unit,
    chooseEpisode: (AnimeEpisode) -> Unit,
    checkEpisodes: (Set<String>) -> Unit,
) {
    if (browse.title == null) {
        item { SearchPanel(browse, editQuery, search) }
    } else {
        item {
            TextButton(onClick = backToResults) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                Spacer(Modifier.width(8.dp))
                Text(if (browse.verificationPage != null) "Back to results" else "Search results")
            }
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(browse.title.name, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                SourceBadge(browse.source)
            }
        }
        if (browse.verificationPage != null) {
            item { AniLightPrompt(browse.verificationPage, openAniLight, retryAniLight) }
        } else if (browse.seasons.isNotEmpty()) item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(browse.seasons, key = { it.url }) { season ->
                    FilterChip(selected = season == browse.season,
                        onClick = { if (season != browse.season || browse.message.isNotBlank()) openSeason(season) },
                        label = { Text(season.label) })
                }
            }
        }
    }
    val busy = if (browse.title == null) browse.results.busy else browse.busy
    val message = if (browse.title == null) browse.results.message else browse.message
    if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
    if (message.isNotBlank()) item {
        Text(message, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    }
    if (browse.title == null) {
        items(browse.results.items, key = { "${it.source}:${it.title.url}" }) { result ->
            Surface(onClick = { openTitle(result) }, shape = panelShape) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Poster(result.title)
                    Spacer(Modifier.width(12.dp))
                    val stackBadge = browse.sourceFilter == null &&
                        (LocalConfiguration.current.screenWidthDp < 360 || LocalDensity.current.fontScale > 1.2f)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(result.title.name, style = MaterialTheme.typography.titleMedium)
                        if (stackBadge) SourceBadge(result.source)
                    }
                    if (browse.sourceFilter == null && !stackBadge) {
                        Spacer(Modifier.width(12.dp))
                        SourceBadge(result.source)
                        Spacer(Modifier.width(4.dp))
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                        tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    } else if (browse.episodes.isNotEmpty()) {
        val checked = browse.checkedUrls
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${browse.episodes.size} videos", Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium)
                val all = checked.size == browse.episodes.size
                TextButton(onClick = {
                    checkEpisodes(if (all) emptySet() else browse.episodes.mapTo(mutableSetOf()) { it.url })
                }) { Text(if (all) "Clear all" else "Select all") }
            }
            if (checked.isEmpty()) Text("Tap a title for one video or check several to download together.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(browse.episodes, key = { it.url }) { episode ->
            val selected = episode.url in checked
            val toggle = { checkEpisodes(if (selected) checked - episode.url else checked + episode.url) }
            Surface(
                onClick = { if (checked.isEmpty()) chooseEpisode(episode) else toggle() },
                shape = panelShape,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(episode.label, Modifier.weight(1f).padding(vertical = 8.dp),
                        style = MaterialTheme.typography.titleSmall)
                    Checkbox(checked = selected, onCheckedChange = { toggle() },
                        modifier = Modifier.semantics { contentDescription = "Select ${episode.label}" })
                }
            }
        }
    }
}

@Composable
private fun AniLightPrompt(page: String, open: () -> Unit, retry: () -> Unit) {
    Surface(shape = panelShape, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Browser verification required", style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite })
            Text(if (page == ANILIGHT_HOME)
                "AniLight asked for a browser check before finding this release. You can search for it on the website."
            else "AniLight asked for a browser check before loading the episodes. You can visit the release page.")
            Text("The website may show ads. Browsing there won’t unlock downloads in Aniharbour.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button(onClick = open, modifier = actionSize, shape = panelShape) {
                Text("Open AniLight · Experimental")
            }
            OutlinedButton(onClick = retry, modifier = actionSize, shape = panelShape) {
                Text("Retry in Aniharbour")
            }
        }
    }
}

@Composable
private fun Poster(title: AnimeTitle) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(56.dp, 80.dp).clip(RoundedCornerShape(8.dp)).background(colors.primaryContainer)
        .clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        // The initial stays visible while loading and when a source has no artwork.
        Text(title.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge,
            color = colors.onPrimaryContainer)
        AsyncImage(model = title, contentDescription = null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun SourceBadge(source: CatalogueSource) {
    val colors = MaterialTheme.colorScheme
    val world = source == CatalogueSource.ANIWORLD
    Surface(
        shape = MaterialTheme.shapes.small,
        color = if (world) colors.primaryContainer else colors.tertiaryContainer,
        contentColor = if (world) colors.onPrimaryContainer else colors.onTertiaryContainer,
    ) {
        Text(source.label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SourcePicker(selected: CatalogueSource?, switchSource: (CatalogueSource?) -> Unit) {
    FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = selected == null, onClick = { switchSource(null) }, label = { Text("All") })
        CatalogueSource.entries.forEach { source ->
            FilterChip(selected = source == selected, onClick = { switchSource(source) },
                label = { Text(source.label) })
        }
    }
    if (selected == CatalogueSource.MIRURO) {
        Text("Experimental · English subtitles are checked when each download starts.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (selected == CatalogueSource.ANILIGHT) {
        Text("Experimental · Search uses AniList. Open a release to check availability on AniLight.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SearchPanel(browse: BrowseState, editQuery: (String) -> Unit, search: () -> Unit) {
    val focus = LocalFocusManager.current
    val enabled = !browse.results.busy && browse.query.trim().length in 2..100
    val submit = {
        focus.clearFocus()
        if (enabled) search()
    }
    Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionTitle("Find an anime", Icons.Default.Search)
            OutlinedTextField(
                value = browse.query, onValueChange = editQuery,
                label = { Text("Anime title") }, singleLine = true,
                placeholder = { Text("Try Bakuman or Neon") },
                modifier = Modifier.fillMaxWidth(), shape = panelShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                trailingIcon = {
                    if (browse.query.isNotEmpty()) IconButton(onClick = { editQuery("") }) {
                        Icon(Icons.Default.Close, "Clear search")
                    }
                },
            )
            Button(onClick = submit, enabled = enabled, modifier = actionSize, shape = panelShape) {
                Text(browse.sourceFilter?.let { "Search ${it.label}" } ?: "Search all sources")
            }
            if (browse.sourceFilter == null) {
                Text("AniLight and Miruro are experimental. Availability varies by episode.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
