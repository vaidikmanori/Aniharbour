package io.github.bl1eaker.aniworld.ui

import io.github.bl1eaker.aniworld.*
import io.github.bl1eaker.aniworld.R
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private const val WELCOME = "Welcome"
private const val DOWNLOADER = "Downloader"
private const val LIBRARY = "Library"
private const val SETTINGS = "Settings"

@Composable
internal fun AniharbourScreen(
    lookup: LookupState,
    browse: BrowseState,
    downloads: List<DownloadEntry>,
    recovery: RecoveryState,
    edit: (String) -> Unit,
    find: () -> Unit,
    select: (EpisodeChoice) -> Unit,
    editQuery: (String) -> Unit,
    search: () -> Unit,
    switchSource: (CatalogueSource) -> Unit,
    openTitle: (CatalogueResult) -> Unit,
    openSeason: (AnimeSeason) -> Unit,
    openAniLight: () -> Unit,
    retryAniLight: () -> Unit,
    backToResults: () -> Unit,
    chooseEpisode: (AnimeEpisode) -> Unit,
    changeEpisode: () -> Unit,
    checkEpisodes: (Set<String>) -> Unit,
    startBatch: (EpisodeBatch) -> Boolean,
    start: (EpisodeChoice, String, String) -> Boolean,
    cancel: (String) -> Unit,
    pause: (String) -> Unit,
    retry: (String, String?, SubtitleMode?) -> Boolean,
    removeStopped: (Set<String>) -> Unit,
    open: (Uri) -> Unit,
    share: (Uri) -> Unit,
    delete: (String) -> Unit,
    chooseFolder: () -> Unit,
    refreshFolder: () -> Unit,
    loadThumbnail: suspend (Uri) -> android.graphics.Bitmap?,
    parallel: Boolean,
    setParallel: (Boolean) -> Unit,
    posterCache: PosterCache,
    subtitleSettings: SubtitleSettings,
    setSubtitleSettings: (SubtitleSettings) -> Unit,
    setUnifiedSearch: (Boolean) -> Unit,
) {
    val appName = stringResource(R.string.app_name)
    val drawer = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val destinationState = rememberSaveableStateHolder()
    var destination by rememberSaveable { mutableStateOf(WELCOME) }
    var previous by rememberSaveable { mutableStateOf(WELCOME) }
    fun openSettings() {
        if (destination != SETTINGS) previous = destination
        destination = SETTINGS
    }
    BackHandler(destination == SETTINGS && drawer.isClosed) { destination = previous }
    ModalNavigationDrawer(
        drawerState = drawer,
        drawerContent = {
            ModalDrawerSheet {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Image(painterResource(R.drawable.twilight), null,
                        Modifier.fillMaxWidth().aspectRatio(2.4f), contentScale = ContentScale.Crop)
                    Text(appName, Modifier.padding(24.dp),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    listOf(WELCOME, DOWNLOADER, LIBRARY, SETTINGS).forEach { item ->
                        NavigationDrawerItem(
                            icon = {
                                val icon = when (item) {
                                    WELCOME -> Icons.Default.Home
                                    DOWNLOADER -> Icons.Default.Search
                                    SETTINGS -> Icons.Default.Settings
                                    else -> Icons.AutoMirrored.Filled.List
                                }
                                Icon(icon, null)
                            },
                            label = { Text(item) },
                            selected = destination == item,
                            onClick = {
                                if (item == SETTINGS) openSettings() else destination = item
                                scope.launch { drawer.close() }
                            },
                            modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                }
            }
        },
    ) {
        Scaffold(topBar = {
            Surface {
                Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp)
                    .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    FilledTonalIconButton(onClick = { scope.launch { drawer.open() } }) {
                        Icon(Icons.Default.Menu, "Open navigation menu")
                    }
                    Text(if (destination == WELCOME) appName else destination, Modifier.padding(start = 12.dp),
                        style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                }
            }
        }) { padding ->
            Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding(),
                contentAlignment = Alignment.TopCenter) {
                destinationState.SaveableStateProvider(destination) {
                    when (destination) {
                        SETTINGS -> SettingsScreen(parallel, setParallel, browse.unifiedSearch, setUnifiedSearch, posterCache, subtitleSettings, setSubtitleSettings)
                        DOWNLOADER -> DownloaderScreen(
                            lookup, browse, downloads, edit, find, select,
                            editQuery, search, switchSource, openTitle, openSeason,
                            openAniLight, retryAniLight, backToResults,
                            chooseEpisode, changeEpisode, checkEpisodes, startBatch, start, cancel, pause, retry,
                            removeStopped, parallel, ::openSettings, subtitleSettings,
                        )
                        LIBRARY -> CompletedLibrary(
                            downloads.filter { it.phase == DownloadPhase.COMPLETED },
                            recovery, open, share, delete, chooseFolder, refreshFolder, loadThumbnail,
                        )
                        WELCOME -> Column(
                            Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
                                .padding(horizontal = 20.dp, vertical = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(20.dp),
                        ) {
                            WelcomePanel(
                                active = downloads.count { it.phase == DownloadPhase.RUNNING ||
                                    it.phase == DownloadPhase.QUEUED },
                                saved = downloads.count { it.phase == DownloadPhase.COMPLETED },
                                onDownload = { destination = DOWNLOADER },
                                onLibrary = { destination = LIBRARY },
                            )
                        }
                    }
                }
            }
        }
    }
}
