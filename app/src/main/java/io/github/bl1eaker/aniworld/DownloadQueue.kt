package io.github.bl1eaker.aniworld

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

enum class DownloadPhase { QUEUED, RUNNING, PAUSED, INTERRUPTED, FAILED, COMPLETED, CANCELLED }
enum class DownloadKind { EPISODE, DIRECT }

data class DownloadEntry(
    val id: String,
    val label: String,
    val kind: DownloadKind,
    val phase: DownloadPhase,
    val message: String,
    val episodeUrl: String? = null,
    val languageId: String? = null,
    val managerId: Long? = null,
    val savedUri: String? = null,
    val progress: Int? = null,
    val fileName: String? = null,
    val folder: String? = null,
    val imported: Boolean = false,
    val checkpoint: String = id,
    val subtitleMode: SubtitleMode? = null,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.BLACK,
    val subtitleLayout: SubtitleLayout = SubtitleLayout(),
) {
    // Older queue entries need no migration. Only stable, validated catalogue addresses are saved.
    val isMiruro: Boolean get() = kind == DownloadKind.EPISODE &&
        episodeUrl?.startsWith(MiruroEpisode.PREFIX) == true
    val subtitleLabel: String get() = when (subtitleMode) {
        SubtitleMode.BURN_IN -> "Burn in subtitles · ${subtitleBackground.label} background · " +
            "${subtitleLayout.size.label} · ${subtitleLayout.position.label}"
        else -> subtitleMode?.label ?: "English Sub"
    }
    val displayLabel: String get() = when {
        isMiruro -> "Miruro · $label · $subtitleLabel"
        isAniLight -> "AniLight · $label"
        else -> label
    }
    val isAniLight: Boolean get() = kind == DownloadKind.EPISODE &&
        episodeUrl?.startsWith(AniLightEpisode.PREFIX) == true
}

/** A running DownloadManager request uses a slot just like an episode export. */
internal fun nextReadyDownload(entries: List<DownloadEntry>, parallel: Boolean): DownloadEntry? {
    val limit = if (parallel) 2 else 1
    if (entries.count { it.phase == DownloadPhase.RUNNING } >= limit) return null
    return entries.firstOrNull { it.phase == DownloadPhase.QUEUED }
}

internal fun restoreQueueEntries(items: List<DownloadEntry>): List<DownloadEntry> = items.map { entry ->
    when {
        entry.phase == DownloadPhase.RUNNING && entry.managerId == null -> entry.copy(
            phase = DownloadPhase.INTERRUPTED,
            message = when {
                entry.kind == DownloadKind.DIRECT -> "Paste the MP4 link again to retry this download."
                entry.isMiruro -> "Interrupted. Retry reuses saved files and restarts any unfinished subtitle processing."
                else -> "Download interrupted. Tap Retry to resolve the episode again."
            },
            progress = null,
        )
        entry.phase == DownloadPhase.QUEUED -> entry.interrupted()
        else -> entry
    }
}

private fun DownloadEntry.interrupted() = copy(
    phase = DownloadPhase.INTERRUPTED,
    message = if (kind == DownloadKind.DIRECT)
        "Paste the MP4 link again to retry this download."
    else "Queued download was interrupted. Tap Retry.",
    progress = null,
)

internal fun mergeRecoveredEntries(
    current: List<DownloadEntry>, videos: List<RecoveredVideo>,
    knownFiles: Set<Pair<String?, String>>,
): List<DownloadEntry> {
    val appEntries = current.filterNot { it.imported }
    val prior = current.filter { it.imported }.associateBy { it.savedUri }
    val recovered = videos.mapNotNull { (uri, name, folder) ->
        if (folder to name in knownFiles) return@mapNotNull null
        prior[uri] ?: DownloadEntry(
            id = UUID.randomUUID().toString(), label = name,
            kind = if (folder == "AniWorld/Other") DownloadKind.DIRECT else DownloadKind.EPISODE,
            phase = DownloadPhase.COMPLETED, message = "Recovered from Movies/AniWorld.",
            savedUri = uri, fileName = name, folder = folder, imported = true,
        )
    }
    return appEntries + recovered
}

/** The app's durable queue. Provider redirects and resolved media URLs are never serialized. */
class DownloadQueue private constructor(app: Context) {
    private val resolver = app.contentResolver
    private val preferences = app.getSharedPreferences("download_queue", Context.MODE_PRIVATE)
    private val manager = app.getSystemService(DownloadManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEntries = MutableStateFlow(restoreQueueEntries(readEntries()))
    val entries = mutableEntries.asStateFlow()
    private val mutableParallel = MutableStateFlow(preferences.getBoolean("parallel_downloads", false))
    val parallelDownloads = mutableParallel.asStateFlow()

    private val preferredSubtitles = MutableStateFlow(SubtitleSettings(
        SubtitleMode.fromPreference(preferences.getString("subtitle_mode", null)),
        SubtitleBackground.fromPreference(preferences.getString("subtitle_background", null)),
        SubtitleLayout.restore(
            preferences.getString("subtitle_size", null), preferences.getString("subtitle_position", null),
        ),
    ))
    val subtitleSettings = preferredSubtitles.asStateFlow()

    fun setSubtitleSettings(settings: SubtitleSettings) {
        preferences.edit {
            putString("subtitle_mode", settings.mode.name)
            putString("subtitle_background", settings.background.name)
            putString("subtitle_size", settings.layout.size.name)
            putString("subtitle_position", settings.layout.position.name)
        }
        preferredSubtitles.value = settings
    }

    fun setParallelDownloads(enabled: Boolean) {
        preferences.edit { putBoolean("parallel_downloads", enabled) }
        mutableParallel.value = enabled
    }

    private val partials = app.noBackupFilesDir.resolve("download-parts")
    private val directLinks = mutableMapOf<String, String>()
    // A paused service may be destroyed. Keep its resolved episode only in this process.
    private val episodeSources = mutableMapOf<String, EpisodeExport>()

    @Synchronized
    internal fun sourceForResume(id: String) = episodeSources[id]

    @Synchronized
    internal fun rememberSource(id: String, source: EpisodeExport) {
        if (get(id)?.phase == DownloadPhase.RUNNING) episodeSources[id] = source
    }

    fun directory(entry: DownloadEntry) = partials.resolve(fingerprint(entry.checkpoint))

    @Synchronized
    fun directLink(id: String) = directLinks[id]

    @Synchronized
    fun forgetLink(id: String) { directLinks.remove(id) }

    init {
        val retained = mutableEntries.value.filter { it.canRestart && it.phase != DownloadPhase.CANCELLED }
            .mapTo(mutableSetOf()) { directory(it) }
        val existing = partials.listFiles().orEmpty()
        scope.launch {
            existing.filterNot { it in retained }.forEach { it.deleteRecursively() }
        }
        // A killed Media3 export cannot resume. Its private output is never a completed video.
        app.filesDir.resolve("video-transfer").listFiles()?.forEach { it.delete() }
        persist(mutableEntries.value)
        scope.launch {
            entries.map { list -> list.any { it.managerId != null && it.phase == DownloadPhase.RUNNING } }
                .distinctUntilChanged()
                .collectLatest { active ->
                    while (active) {
                        runCatching { refreshDirect() }
                        delay(2.seconds)
                    }
                }
        }
    }

    @Synchronized
    fun enqueue(choice: EpisodeChoice, input: String, label: String): DownloadEntry {
        val source = CatalogueSource.entries.firstOrNull { it.label == choice.provider }
        if (source == CatalogueSource.ANILIGHT || source == CatalogueSource.MIRURO) {
            require(input == choice.url)
            val batch = EpisodeBatch(requireNotNull(choice.seriesTitle), listOf(AnimeEpisode(label, input)),
                requireNotNull(choice.language), source, choice.subtitleMode, choice.subtitleBackground)
            // As with a single AniWorld episode, an explicit second copy is allowed.
            val entry = batch.newEntries(emptyList(), preferredSubtitles.value.layout).single()
            replace(mutableEntries.value + entry)
            return entry
        }
        val parsed = VideoInput.parse(input)
        val kind = if (parsed.episode) DownloadKind.EPISODE else DownloadKind.DIRECT
        require((kind == DownloadKind.DIRECT && choice.provider == "Direct") ||
            (kind == DownloadKind.EPISODE && choice.language != null)) {
            "Choose an available episode language."
        }
        val entry = DownloadEntry(
            id = UUID.randomUUID().toString(),
            label = label.take(120),
            kind = kind,
            phase = DownloadPhase.QUEUED,
            message = "Queued",
            episodeUrl = if (parsed.episode) parsed.url.toASCIIString() else null,
            languageId = choice.language?.siteId,
            fileName = if (parsed.episode) parsed.episodeFileName(choice.seriesTitle) else null,
            folder = if (parsed.episode) parsed.episodeFolder(choice.seriesTitle) else "AniWorld/Other",
        )
        replace(mutableEntries.value + entry)
        if (kind == DownloadKind.DIRECT) directLinks[entry.id] = parsed.url.toASCIIString()
        return entry
    }

    @Synchronized
    fun enqueue(batch: EpisodeBatch): List<DownloadEntry> {
        val current = mutableEntries.value
        val additions = batch.newEntries(current, preferredSubtitles.value.layout)
        if (additions.isNotEmpty()) replace(current + additions)
        return additions
    }

    @Synchronized
    fun failToStart(ids: Set<String>) {
        replace(mutableEntries.value.map { entry ->
            if (entry.id in ids && entry.phase == DownloadPhase.QUEUED) entry.copy(
                phase = DownloadPhase.FAILED,
                message = if (entry.kind == DownloadKind.DIRECT) "Paste the MP4 link again to retry."
                    else "Android could not start the download. Tap Retry with the app open.",
            ) else entry
        })
    }

    @Synchronized
    fun get(id: String): DownloadEntry? = mutableEntries.value.firstOrNull { it.id == id }

    @Synchronized
    fun retry(id: String, link: String? = null, mode: SubtitleMode? = null): Boolean {
        val entry = get(id) ?: return false
        if (!entry.canRestart) return false
        if (entry.kind == DownloadKind.DIRECT) {
            if (link != null) {
                val input = runCatching { VideoInput.parse(link) }.getOrNull() ?: return false
                if (input.episode) return false
                directLinks[id] = input.url.toASCIIString()
            }
            if (id !in directLinks) return false
        }
        if (mode != null && entry.isMiruro && mode != entry.subtitleMode) {
            val next = entry.copy(phase = DownloadPhase.QUEUED, message = "Queued", progress = null, subtitleMode = mode)
            replace(mutableEntries.value.map { if (it.id == id) next else it })
        } else update(id, DownloadPhase.QUEUED, "Queued", progress = entry.progress)
        return true
    }

    @Synchronized
    fun pause(id: String) {
        val entry = get(id) ?: return
        if (!entry.canPause) return
        if (entry.isMiruro && entry.subtitleMode != null) {
            val files = SubtitleFiles(directory(entry), entry.subtitleMode, entry.subtitleBackground, entry.subtitleLayout)
            if (files.hasInputs && !files.finished.isFile) {
                update(id, DownloadPhase.PAUSED, "Paused. Resume restarts subtitle processing using the downloaded video.")
                return
            }
        }
        val percent = entry.progress?.let { " · $it%" }.orEmpty()
        update(id, DownloadPhase.PAUSED, "Paused$percent", entry.progress)
    }

    @Synchronized
    fun removeStopped(ids: Set<String>) {
        val current = mutableEntries.value
        val remaining = current.withoutStopped(ids)
        if (remaining.size != current.size) {
            replace(remaining)
            current.filter { it.id in ids && it.phase.isStopped }.forEach { discard(it) }
        }
    }

    @Synchronized
    fun update(
        id: String,
        phase: DownloadPhase,
        message: String,
        progress: Int? = null,
        managerId: Long? = null,
        savedUri: Uri? = null,
    ) {
        val old = get(id) ?: return
        // Late Media3 callbacks must not turn a cancelled item into a completed one.
        if (old.phase == DownloadPhase.CANCELLED && phase != DownloadPhase.QUEUED) return
        if (old.phase == DownloadPhase.PAUSED && phase !in setOf(DownloadPhase.QUEUED, DownloadPhase.CANCELLED)) return
        val updated = old.copy(phase = phase, message = message, progress = progress,
            checkpoint = if (phase == DownloadPhase.CANCELLED) UUID.randomUUID().toString() else old.checkpoint,
            managerId = managerId ?: old.managerId, savedUri = savedUri?.toString() ?: old.savedUri)
        val next = mutableEntries.value.map { if (it.id == id) updated else it }
        if (old.phase != phase || old.managerId != updated.managerId || old.savedUri != updated.savedUri) {
            replace(next)
            if (phase.isStopped || phase == DownloadPhase.COMPLETED) episodeSources.remove(id)
            if (phase == DownloadPhase.CANCELLED || phase == DownloadPhase.COMPLETED) discard(old)
        } else {
            mutableEntries.value = next
        }
    }

    private fun discard(entry: DownloadEntry) {
        episodeSources.remove(entry.id)
        directLinks.remove(entry.id)
        scope.launch { directory(entry).deleteRecursively() }
    }

    @Synchronized
    fun cancel(id: String) {
        val entry = get(id) ?: return
        if (entry.phase !in setOf(DownloadPhase.QUEUED, DownloadPhase.RUNNING, DownloadPhase.PAUSED)) return
        entry.managerId?.let { manager.remove(it) }
        update(id, DownloadPhase.CANCELLED, "Download cancelled.")
    }

    /** Remove an app-owned completed file before removing its library entry. */
    @Synchronized
    fun deleteCompleted(id: String): Boolean {
        val entry = get(id) ?: return false
        if (entry.phase != DownloadPhase.COMPLETED || entry.savedUri == null) return false
        val removed = if (entry.imported) {
            DocumentsContract.deleteDocument(resolver, entry.savedUri.toUri())
        } else if (entry.managerId != null) {
            manager.remove(entry.managerId) > 0
        } else {
            resolver.delete(entry.savedUri.toUri(), null, null) > 0
        }
        if (removed) replace(mutableEntries.value.filterNot { it.id == id })
        return removed
    }

    /** Rebuild recovered entries only after a complete scan of the selected folder. */
    @Synchronized
    fun reconcileRecovered(videos: List<RecoveredVideo>) {
        val current = mutableEntries.value
        val knownFiles = current.filter { !it.imported && it.phase == DownloadPhase.COMPLETED }
            .mapNotNull { entry ->
                val actualName = entry.savedUri?.let { saved ->
                    runCatching {
                        resolver.query(saved.toUri(),
                            arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull()
                } ?: entry.fileName
                actualName?.let { entry.folder to it }
            }.toSet()
        val updated = mergeRecoveredEntries(current, videos, knownFiles)
        if (updated != current) replace(updated)
    }

    @Synchronized
    fun interruptQueued() {
        val current = mutableEntries.value
        if (current.any { it.phase == DownloadPhase.QUEUED }) {
            replace(current.map { if (it.phase == DownloadPhase.QUEUED) it.interrupted() else it })
        }
    }

    /** DownloadManager survives app process death; query it again on launch and while active. */
    fun refreshDirect() {
        val active = entries.value.filter { it.managerId != null && it.phase == DownloadPhase.RUNNING }
        for (entry in active) {
            val downloadId = entry.managerId ?: continue
            val cursor = manager.query(DownloadManager.Query().setFilterById(downloadId))
            cursor?.use {
                if (!it.moveToFirst()) {
                    update(entry.id, DownloadPhase.FAILED, "Download was removed. Paste the MP4 link again.")
                    return@use
                }
                val status = it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                val done = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
                val total = it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                when (status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        val uri = manager.getUriForDownloadedFile(downloadId)
                        if (uri != null) update(entry.id, DownloadPhase.COMPLETED,
                            "Video saved in Movies/AniWorld.", progress = 100, savedUri = uri)
                        else update(entry.id, DownloadPhase.FAILED,
                            "Saved video is unavailable. Check Android Downloads.")
                    }
                    DownloadManager.STATUS_FAILED -> update(entry.id, DownloadPhase.FAILED,
                        "Download failed. Paste the MP4 link again to retry.")
                    DownloadManager.STATUS_PAUSED -> update(entry.id, DownloadPhase.RUNNING,
                        "Download paused by Android. Check your connection.")
                    else -> update(entry.id, DownloadPhase.RUNNING, "Downloading video…",
                        if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else null)
                }
            } ?: update(entry.id, DownloadPhase.FAILED, "Download is unavailable. Paste the MP4 link again.")
        }
    }

    private fun readEntries(): List<DownloadEntry> = runCatching {
        val array = JSONArray(preferences.getString("entries", "[]"))
        (0 until array.length()).mapNotNull { index ->
            val item = array.optJSONObject(index) ?: return@mapNotNull null
            val kind = runCatching { DownloadKind.valueOf(item.getString("kind")) }.getOrNull()
                ?: return@mapNotNull null
            val phase = runCatching { DownloadPhase.valueOf(item.getString("phase")) }.getOrNull()
                ?: return@mapNotNull null
            DownloadEntry(
                id = item.getString("id"),
                subtitleMode = SubtitleMode.entries.firstOrNull { it.name == item.optString("subtitleMode") },
                subtitleBackground = SubtitleBackground.fromPreference(item.optString("subtitleBackground")),
                subtitleLayout = SubtitleLayout.restore(item.optString("subtitleSize"), item.optString("subtitlePosition")),
                checkpoint = item.optString("checkpoint", item.getString("id")),
                progress = item.optInt("progress", -1).takeIf { it in 0..100 },
                label = item.getString("label"), kind = kind,
                phase = phase, message = item.optString("message"),
                episodeUrl = item.optString("episodeUrl").takeIf { it.isNotEmpty() },
                languageId = item.optString("languageId").takeIf { it.isNotEmpty() },
                managerId = item.optLong("managerId", -1).takeIf { it >= 0 },
                savedUri = item.optString("savedUri").takeIf { it.isNotEmpty() },
                fileName = item.optString("fileName").takeIf { it.isNotEmpty() },
                folder = item.optString("folder").takeIf { it.isNotEmpty() },
                imported = item.optBoolean("imported"),
            )
        }
    }.getOrDefault(emptyList())

    private fun persist(items: List<DownloadEntry>) {
        val array = JSONArray()
        items.forEach { entry ->
            array.put(JSONObject().apply {
                put("id", entry.id)
                entry.subtitleMode?.let {
                    put("subtitleMode", it.name)
                    put("subtitleBackground", entry.subtitleBackground.name)
                    put("subtitleSize", entry.subtitleLayout.size.name)
                    put("subtitlePosition", entry.subtitleLayout.position.name)
                }
                if (entry.checkpoint != entry.id) put("checkpoint", entry.checkpoint)
                entry.progress?.let { put("progress", it) }
                put("label", entry.label)
                put("kind", entry.kind.name)
                put("phase", entry.phase.name)
                put("message", entry.message)
                entry.episodeUrl?.let { put("episodeUrl", it) }
                entry.languageId?.let { put("languageId", it) }
                entry.managerId?.let { put("managerId", it) }
                entry.savedUri?.let { put("savedUri", it) }
                entry.fileName?.let { put("fileName", it) }
                entry.folder?.let { put("folder", it) }
                if (entry.imported) put("imported", true)
            })
        }
        // Do not publish the new queue state if the synchronous write failed.
        val editor = preferences.edit()
        editor.putString("entries", array.toString())
        if (!editor.commit()) {
            throw IOException("Could not save the download queue.")
        }
    }

    private fun replace(items: List<DownloadEntry>) {
        persist(items)
        mutableEntries.value = items
    }

    companion object {
        @Volatile private var instance: DownloadQueue? = null
        fun get(context: Context): DownloadQueue = instance ?: synchronized(this) {
            instance ?: DownloadQueue(context.applicationContext).also { instance = it }
        }
    }
}
