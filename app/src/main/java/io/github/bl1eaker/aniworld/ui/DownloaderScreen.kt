package io.github.bl1eaker.aniworld.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.bl1eaker.aniworld.*

private enum class DownloadTab { Browse, Link, Queue }

@Composable
internal fun DownloaderScreen(
    lookup: LookupState,
    browse: BrowseState,
    downloads: List<DownloadEntry>,
    edit: (String) -> Unit,
    find: () -> Unit,
    select: (EpisodeChoice) -> Unit,
    editQuery: (String) -> Unit,
    search: () -> Unit,
    switchSource: (CatalogueSource?) -> Unit,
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
    parallel: Boolean,
    openSettings: () -> Unit,
    subtitleSettings: SubtitleSettings,
) {
    var tab by rememberSaveable { mutableStateOf(DownloadTab.Browse) }
    val focus = LocalFocusManager.current
    val browsing = tab == DownloadTab.Browse
    val pending = downloads.filter { it.phase != DownloadPhase.COMPLETED }
    val active = pending.count { it.phase == DownloadPhase.RUNNING || it.phase == DownloadPhase.QUEUED }
    // Keep each saver in a stable position when returning from Settings and switching sources.
    val resultsState = rememberSaveable(browse.searchSources, saver = LazyListState.Saver) { LazyListState() }
    val seasonState = rememberSaveable(browse.season?.url, saver = LazyListState.Saver) { LazyListState() }
    val queueState = rememberLazyListState()
    val linkScroll = rememberScrollState()
    val single = browse.selectedEpisode
    val checked = browse.checkedUrls
    var confirmingBatch by rememberSaveable(browse.source, browse.season?.url) { mutableStateOf(false) }
    val showQueue = {
        queueState.requestScrollToItem(0)
        tab = DownloadTab.Queue
    }

    BackHandler(browsing && browse.title != null) {
        if (checked.isEmpty()) backToResults() else checkEpisodes(emptySet())
    }
    Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
        TabRow(selectedTabIndex = tab.ordinal) {
            DownloadTab.entries.forEach { item ->
                Tab(selected = item == tab, onClick = {
                    focus.clearFocus()
                    tab = item
                }, text = {
                    Text(if (item == DownloadTab.Queue && active > 0) "Queue ($active)" else item.name)
                })
            }
        }
        when (tab) {
            DownloadTab.Browse -> {
                if (browse.title == null) SourcePicker(browse.sourceFilter) {
                    focus.clearFocus()
                    switchSource(it)
                }
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    state = if (browse.title == null) resultsState else seasonState,
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    catalogue(browse, editQuery, search, openTitle, openSeason,
                        openAniLight, retryAniLight, backToResults, chooseEpisode, checkEpisodes)
                }
                if (checked.isNotEmpty()) {
                    Surface(shadowElevation = 6.dp) {
                        Row(Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TextButton(onClick = { checkEpisodes(emptySet()) }) { Text("Clear") }
                            Button(onClick = { confirmingBatch = true },
                                modifier = Modifier.weight(1f).heightIn(min = 48.dp), shape = panelShape) {
                                val action = if (browse.source == CatalogueSource.MIRURO) "Choose subtitles" else "Choose language"
                                Text("$action · ${checked.size} selected")
                            }
                        }
                    }
                    if (confirmingBatch) {
                        BatchDialog(browse, subtitleSettings, dismiss = { confirmingBatch = false }) { language, settings ->
                            confirmingBatch = false
                            val batch = browse.batch(language)
                            val selection = if (settings == null) batch else batch.copy(
                                subtitleMode = settings.mode, subtitleBackground = settings.background,
                            )
                            if (startBatch(selection)) {
                                checkEpisodes(emptySet())
                                showQueue()
                            }
                        }
                    }
                }
                if (single != null) {
                    var settings by rememberSaveable(single.url) { mutableStateOf(subtitleSettings) }
                    AlertDialog(
                        onDismissRequest = changeEpisode,
                        title = { Text(single.label, maxLines = 2) },
                        text = {
                            Column(Modifier.verticalScroll(rememberScrollState())) {
                                if (lookup.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                if (lookup.message.isNotEmpty()) Text(lookup.message)
                                if (browse.source == CatalogueSource.MIRURO) SubtitleOptions(settings) { settings = it }
                                else if (lookup.choices.isNotEmpty()) LanguagePicker(lookup, select, browse.source)
                            }
                        },
                        confirmButton = {
                            val choice = lookup.selectedChoice?.let {
                                if (browse.source == CatalogueSource.MIRURO) {
                                    it.copy(subtitleMode = settings.mode, subtitleBackground = settings.background)
                                } else it
                            }
                            if (!lookup.busy && lookup.choices.isEmpty()) {
                                TextButton(onClick = { chooseEpisode(single) }) { Text("Try again") }
                            } else {
                                Button(enabled = choice != null, onClick = {
                                    if (choice != null && start(choice, single.url, "${single.label} · ${choice.label}")) {
                                        changeEpisode()
                                        showQueue()
                                    }
                                }) { Text("Queue download") }
                            }
                        },
                        dismissButton = { TextButton(onClick = changeEpisode) { Text("Cancel") } },
                    )
                }
            }
            DownloadTab.Link -> Column(
                Modifier.fillMaxWidth().verticalScroll(linkScroll).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LinkPanel(lookup, edit, find)
                if (lookup.choices.any { it.language != null }) LanguagePicker(lookup, select)
                if (lookup.choices.isNotEmpty()) {
                    val choice = lookup.selectedChoice
                    Button(enabled = choice != null, modifier = actionSize, shape = panelShape,
                        onClick = {
                            if (choice != null) {
                                val label = if (choice.provider == "Direct") "Direct MP4" else "Episode · ${choice.label}"
                                if (start(choice, lookup.input, label)) {
                                    edit("")
                                    showQueue()
                                }
                            }
                        }) { Text("Queue download") }
                }
            }
            DownloadTab.Queue -> QueuePanel(
                pending, queueState, parallel, openSettings, cancel, pause, retry, removeStopped,
                browse = { tab = DownloadTab.Browse },
            )
        }
    }
}

@Composable
private fun QueuePanel(
    pending: List<DownloadEntry>,
    state: LazyListState,
    parallel: Boolean,
    openSettings: () -> Unit,
    cancel: (String) -> Unit,
    pause: (String) -> Unit,
    retry: (String, String?, SubtitleMode?) -> Boolean,
    removeStopped: (Set<String>) -> Unit,
    browse: () -> Unit,
) {
    val running = pending.filter { it.phase == DownloadPhase.RUNNING }
    val waiting = pending.filter { it.phase == DownloadPhase.QUEUED }
    val paused = pending.filter { it.phase == DownloadPhase.PAUSED }
    val stopped = pending.filter { it.phase.isStopped }
    var clearing by remember { mutableStateOf<Set<String>?>(null) }
    clearing?.let { ids ->
        AlertDialog(
            onDismissRequest = { clearing = null },
            title = { Text(if (ids.size == 1) "Clear 1 stopped download?" else "Clear ${ids.size} stopped downloads?") },
            text = {
                Text("This deletes partial downloads and removes their retry shortcuts. Active downloads and saved videos stay in place.")
            },
            confirmButton = {
                TextButton(onClick = {
                    clearing = null
                    removeStopped(ids)
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { clearing = null }) { Text("Keep") } },
        )
    }
    LazyColumn(
        state = state, contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Surface(shape = panelShape, color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(if (pending.isEmpty()) "Your queue is empty"
                        else "${running.size} active · ${waiting.size} waiting · ${paused.size} paused",
                        style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = openSettings) {
                        Icon(Icons.Default.Settings, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(if (parallel) "Parallel downloads · Up to 2" else "One download at a time")
                    }
                    Text("Completed downloads appear in Library.", style = MaterialTheme.typography.bodyMedium)
                    if (pending.isEmpty()) {
                        TextButton(onClick = browse) { Text("Browse anime") }
                    }
                }
            }
        }
        items(running + waiting + paused, key = { it.id }) { QueueCard(it, cancel, pause, retry, removeStopped) }
        if (stopped.isNotEmpty()) {
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Stopped (${stopped.size})", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { clearing = stopped.mapTo(mutableSetOf()) { it.id } }) {
                        Text("Clear stopped")
                    }
                }
            }
            items(stopped.asReversed(), key = { it.id }) { QueueCard(it, cancel, pause, retry, removeStopped) }
        }
    }
}

@Composable
private fun BatchDialog(browse: BrowseState, defaults: SubtitleSettings, dismiss: () -> Unit,
                        queue: (EpisodeLanguage, SubtitleSettings?) -> Unit) {
    val source = browse.source
    val count = browse.checkedUrls.size
    val miruro = source == CatalogueSource.MIRURO
    var settings by rememberSaveable { mutableStateOf(defaults) }
    var selected by rememberSaveable { mutableStateOf(if (miruro) EpisodeLanguage.ENGLISH_SUB else null) }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (miruro) "Miruro · $count selected" else "${source.label} · Download language") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Each video starts with a language check. If the language is missing, " +
                    "the queue moves on. Matching queued or saved videos are skipped.")
                if (miruro) SubtitleOptions(settings) { settings = it }
                else browse.batchLanguages().forEach { language ->
                    LanguageOption(language, selected == language, enabled = true) { selected = language }
                }
                if (browse.batchLanguages().isEmpty()) Text("No English versions for these episodes.")
            }
        },
        confirmButton = {
            Button(enabled = selected != null, onClick = { selected?.let { queue(it, settings.takeIf { miruro }) } }) {
                Text(if (count == 1) "Queue 1 video" else "Queue $count videos")
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
private fun LinkPanel(lookup: LookupState, edit: (String) -> Unit, find: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val focus = LocalFocusManager.current
    val canSearch = lookup.input.isNotBlank() && !lookup.busy
    val submit = {
        focus.clearFocus()
        if (canSearch) find()
    }
    Surface(shape = panelShape, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionTitle("Video link", Icons.Default.PlayArrow, Modifier.weight(1f))
                if (lookup.choices.isNotEmpty()) {
                    IconButton(onClick = submit) { Icon(Icons.Default.Refresh, "Refresh video options") }
                }
            }
            OutlinedTextField(
                value = lookup.input,
                onValueChange = edit,
                enabled = !lookup.busy,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Episode or MP4 URL") },
                shape = RoundedCornerShape(12.dp),
                singleLine = true,
                isError = !lookup.busy && lookup.message.isNotEmpty(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                trailingIcon = {
                    if (lookup.input.isEmpty()) {
                        TextButton(onClick = { clipboard.getText()?.let { edit(it.text.trim()) } }) { Text("Paste") }
                    } else {
                        IconButton(onClick = { edit("") }, enabled = !lookup.busy) {
                            Icon(Icons.Default.Close, "Clear link")
                        }
                    }
                },
            )
            if (lookup.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (lookup.message.isNotEmpty()) {
                Text(
                    lookup.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (lookup.busy) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            if (lookup.choices.isEmpty() && !lookup.busy) {
                Button(onClick = submit, enabled = canSearch, modifier = actionSize, shape = panelShape) {
                    Text("Find video")
                }
            }
        }
    }
}

@Composable
private fun LanguagePicker(lookup: LookupState, select: (EpisodeChoice) -> Unit,
    source: CatalogueSource = CatalogueSource.ANIWORLD) {
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Download language", style = MaterialTheme.typography.titleMedium)
        for (language in source.languages) {
            val choice = lookup.choices.firstOrNull { it.language == language }
            if (choice == null && (source == CatalogueSource.ANILIGHT || language == EpisodeLanguage.ENGLISH_SUB)) continue
            LanguageOption(language, choice != null && choice == lookup.selectedChoice,
                enabled = choice != null) { choice?.let(select) }
        }
    }
}

@Composable
private fun LanguageOption(language: EpisodeLanguage, selected: Boolean, enabled: Boolean, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        selected = selected, onClick = choose, enabled = enabled,
        modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
        shape = RoundedCornerShape(14.dp),
        color = if (selected) colors.primaryContainer else colors.surface,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(language.label, style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) colors.onSurface else colors.onSurfaceVariant)
                Text(if (enabled) language.description else "Unavailable via VOE",
                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            }
            RadioButton(selected = selected, enabled = enabled, onClick = null)
        }
    }
}

@Composable
private fun QueueCard(
    entry: DownloadEntry,
    cancel: (String) -> Unit,
    pause: (String) -> Unit,
    retry: (String, String?, SubtitleMode?) -> Boolean,
    removeStopped: (Set<String>) -> Unit,
) {
    val running = entry.phase == DownloadPhase.RUNNING
    val paused = entry.phase == DownloadPhase.PAUSED
    val action = if (paused) "Resume" else "Retry"
    // Never save a signed URL through rememberSaveable.
    var prompt by remember(entry.id) { mutableStateOf(false) }
    if (prompt) {
        var link by remember { mutableStateOf("") }
        var invalid by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { prompt = false },
            title = { Text("$action direct download") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Paste the link to the same MP4. If the source cannot resume, the download will restart.")
                    OutlinedTextField(value = link, onValueChange = { link = it; invalid = false },
                        singleLine = true, label = { Text("HTTPS MP4 link") }, isError = invalid)
                    if (invalid) Text("Enter a valid HTTPS MP4 link.")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (retry(entry.id, link, null)) prompt = false else invalid = true
                }) { Text(action) }
            },
            dismissButton = { TextButton(onClick = { prompt = false }) { Text("Back") } },
        )
    }
    val colors = MaterialTheme.colorScheme
    Surface(shape = panelShape, modifier = Modifier.fillMaxWidth(),
        border = if (running) BorderStroke(1.dp, colors.primary) else null) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.displayLabel,
                        style = MaterialTheme.typography.titleSmall)
                    Text(entry.message, style = MaterialTheme.typography.bodyMedium,
                        color = if (entry.phase == DownloadPhase.FAILED) colors.error else colors.onSurfaceVariant,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            if (entry.isMiruro && entry.phase == DownloadPhase.FAILED) {
                val other = if (entry.subtitleMode == SubtitleMode.EMBED) SubtitleMode.BURN_IN else SubtitleMode.EMBED
                TextButton(onClick = { retry(entry.id, null, other) }) {
                    Text(if (other == SubtitleMode.EMBED) "Retry and embed subtitles"
                        else "Retry and burn in subtitles (${entry.subtitleBackground.label.lowercase()} background)")
                }
            }
            Row(Modifier.align(Alignment.End)) {
                if (entry.phase.isStopped) {
                    TextButton(onClick = { removeStopped(setOf(entry.id)) }) { Text("Remove") }
                } else {
                    TextButton(onClick = { cancel(entry.id) }) { Text("Cancel") }
                }
                if (entry.canPause) {
                    TextButton(onClick = { pause(entry.id) }) { Text("Pause") }
                }
                if (entry.canRestart) {
                    TextButton(onClick = {
                        if (!retry(entry.id, null, null) && entry.kind == DownloadKind.DIRECT) prompt = true
                    }) { Text(action) }
                }
            }
            if (running || (paused && entry.progress != null)) {
                val progress = entry.progress
                if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                else LinearProgressIndicator(progress = { progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

@Composable
internal fun SubtitleOptions(selected: SubtitleSettings, select: (SubtitleSettings) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("English subtitles", style = MaterialTheme.typography.titleMedium)
        Text("For Miruro episodes with separate captions. Saves one MP4.", style = MaterialTheme.typography.bodySmall)
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SubtitleMode.entries.forEach { mode ->
                val active = mode == selected.mode
                Surface(selected = active, onClick = { select(selected.copy(mode = mode)) },
                    shape = panelShape, modifier = Modifier.fillMaxWidth().semantics { role = Role.RadioButton },
                    color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(mode.label, style = MaterialTheme.typography.titleSmall)
                            Text(if (mode == SubtitleMode.EMBED) "Switch on or off in compatible players. Original video quality."
                                else "Always visible. Re-encoding takes longer and uses more battery.",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        RadioButton(selected = active, onClick = null)
                    }
                }
            }
        }
        if (selected.mode == SubtitleMode.BURN_IN) {
            Text("Subtitle background", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SubtitleBackground.entries.forEach { background ->
                    val active = background == selected.background
                    Row(
                        Modifier.heightIn(min = 48.dp).selectable(
                            selected = active, role = Role.RadioButton,
                            onClick = { select(selected.copy(background = background)) },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RadioButton(selected = active, onClick = null)
                        Text(background.label, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Text(
                if (selected.background == SubtitleBackground.BLACK) "A dark box appears behind each line."
                else "A thin black outline keeps white text readable on bright scenes.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
