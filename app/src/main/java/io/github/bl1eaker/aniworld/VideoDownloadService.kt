package io.github.bl1eaker.aniworld

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.IBinder
import android.os.StatFs
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.effect.OverlayEffect
import androidx.media3.exoplayer.hls.HlsDataSourceFactory
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.InAppMuxer
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

@androidx.annotation.OptIn(UnstableApi::class)
class VideoDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var queue: DownloadQueue
    private val pendingChoices = mutableMapOf<String, EpisodeChoice>()
    private val exports = mutableMapOf<String, Job>()
    private val encoder = Mutex()
    private var latestStart = 0
    private var stopping = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        queue = DownloadQueue.get(this)
        // Provider URLs may contain credentials in their query parameters.
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "Video downloads", NotificationManager.IMPORTANCE_LOW),
        )
        // DownloadManager may finish independently while an episode is waiting for a slot.
        scope.launch {
            val running = queue.entries.map { entries ->
                entries.filter { it.phase == DownloadPhase.RUNNING }.map { it.id }
            }.distinctUntilChanged()
            combine(running, queue.parallelDownloads) { _, _ ->
                if (latestStart != 0) schedule()
            }.collect()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latestStart = startId
        val id = intent?.getStringExtra(ENTRY_ID)
        if (intent?.action == CANCEL || intent?.action == PAUSE) {
            if (id != null) {
                if (intent.action == PAUSE) queue.pause(id) else queue.cancel(id)
                if (queue.get(id)?.phase in setOf(DownloadPhase.PAUSED, DownloadPhase.CANCELLED)) {
                    pendingChoices.remove(id)
                    exports[id]?.cancel()
                }
            }
        } else {
            startForeground(NOTIFICATION_ID, notification(queue.entries.value))
            val url = intent?.getStringExtra("url")
            val provider = intent?.getStringExtra("provider")
            if (id != null && url != null && provider != null && queue.get(id)?.phase == DownloadPhase.QUEUED) {
                pendingChoices[id] = EpisodeChoice("", url, provider)
            }
        }
        schedule()
        return START_NOT_STICKY
    }

    // All admissions and cancellations run on the main thread. Reserve a slot before launching.
    private fun schedule() {
        if (stopping || latestStart == 0) return
        while (true) {
            val entry = nextReadyDownload(queue.entries.value, queue.parallelDownloads.value) ?: break
            // A rapid Resume must wait for the previous writer to close the same file.
            if (entry.id in exports) break
            val supplied = pendingChoices.remove(entry.id)
            queue.update(entry.id, DownloadPhase.RUNNING, "Preparing download…", entry.progress)
            val job = scope.launch(start = CoroutineStart.LAZY) { download(entry, supplied) }
            exports[entry.id] = job
            job.invokeOnCompletion {
                scope.launch {
                    if (exports.remove(entry.id, job)) schedule()
                }
            }
            job.start()
        }
        val entries = queue.entries.value
        if (exports.isEmpty() && entries.none { it.phase == DownloadPhase.QUEUED }) {
            // Android owns any legacy DownloadManager requests and can finish them without this service.
            if (stopSelfResult(latestStart)) {
                latestStart = 0
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification(entries))
        }
    }

    private suspend fun download(entry: DownloadEntry, supplied: EpisodeChoice?) {
        val id = entry.id
        val output = File(filesDir, "video-transfer/${UUID.randomUUID()}.mp4")
        var published: Uri? = null
        try {
            val prepared = prepare(entry, supplied, output)
            currentCoroutineContext().ensureActive()
            update(id, "Saving video…")
            try {
                // Capture the URI even if cancellation happens on the return to the main thread.
                withContext(Dispatchers.IO) { published = publish(prepared.file, prepared.name, prepared.folder) }
                currentCoroutineContext().ensureActive()
                queue.update(id, DownloadPhase.COMPLETED, "Video saved in Movies/AniWorld.", savedUri = published)
                published = null
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                throw SourceException("Could not save the video. Check available storage and try again.")
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (error is ExpiredLink && entry.kind == DownloadKind.DIRECT) queue.forgetLink(id)
            queue.update(id, DownloadPhase.FAILED, error.userMessage(), queue.get(id)?.progress)
        } finally {
            published?.let { runCatching { contentResolver.delete(it, null, null) } }
            output.delete()
        }
    }

    private class Prepared(val file: File, val name: String, val folder: String)

    private suspend fun prepare(entry: DownloadEntry, supplied: EpisodeChoice?, output: File): Prepared {
        val id = entry.id
        val subtitles = if (entry.isMiruro) {
            SubtitleFiles(queue.directory(entry), requireNotNull(entry.subtitleMode), entry.subtitleBackground, entry.subtitleLayout)
        } else null
        if (subtitles == null || (!subtitles.finished.isFile && !subtitles.hasInputs)) {
            if (subtitles != null) update(id, "Fetching video and English subtitles…", entry.progress)
            val directory = subtitles?.segments ?: queue.directory(entry)
            val previous = queue.sourceForResume(id)
            var resolved = previous ?: if (entry.kind == DownloadKind.DIRECT) {
                val link = queue.directLink(id) ?: throw SourceException("Paste the MP4 link again.")
                EpisodeExport(ResolvedVideo(link), "${getString(R.string.app_name)}-$id.mp4", "AniWorld/Other")
            } else entry.resolveForExport(supplied)
            val file = try {
                transfer(entry, resolved, output, directory)
            } catch (error: IOException) {
                currentCoroutineContext().ensureActive()
                if (previous == null) throw error
                // A signed address retained across Pause may have expired. Resolve afresh once.
                output.delete()
                update(id, "Refreshing episode link…", entry.progress)
                resolved = entry.resolveForExport(null)
                transfer(entry, resolved, output, directory)
            }
            currentCoroutineContext().ensureActive()
            if (subtitles == null) return Prepared(file, resolved.fileName, resolved.folder)
            withContext(Dispatchers.IO) {
                try {
                    subtitles.retain(file, requireNotNull(resolved.captions))
                } catch (_: IOException) {
                    throw SourceException("Could not save the subtitle inputs. Check available storage and retry.")
                }
            }
        }
        if (!subtitles.finished.isFile) processSubtitles(id, requireNotNull(entry.subtitleMode), subtitles)
        withContext(Dispatchers.IO) { checkSpace(subtitles.finished) }
        return Prepared(subtitles.finished, requireNotNull(entry.fileName), requireNotNull(entry.folder))
    }

    private fun checkSpace(file: File) {
        // Estimate using currently free space. The actual encoded size may vary.
        if (StatFs(file.path).availableBytes < file.length()) {
            throw SourceException("Free some space on your phone, then retry. The downloaded video is saved.")
        }
    }

    private suspend fun processSubtitles(id: String, mode: SubtitleMode, files: SubtitleFiles) {
        fun report(stage: String, percent: Int?) {
            update(id, stage + (percent?.let { " · $it%" } ?: "…"), percent)
        }
        update(id, "Checking downloaded video and English subtitles…")
        try {
            val (source, timeline) = withContext(Dispatchers.IO) {
                files.work.delete()
                checkSpace(files.video)
                val source = SubtitleVideo.inspect(files.video)
                source to files.timeline().forVideo(source.durationMs)
            }
            when (mode) {
                SubtitleMode.EMBED -> withContext(Dispatchers.IO) {
                    TimedTextMp4.embed(files.video, files.work, timeline) { progress ->
                        withContext(Dispatchers.Main) { report("Embedding subtitles", progress) }
                    }
                }
                SubtitleMode.BURN_IN -> {
                    if (encoder.isLocked) update(id, "Waiting to burn in subtitles…")
                    encoder.withLock {
                        val captions = CaptionOverlay(timeline, files.background, files.layout)
                        val overlay = OverlayEffect(listOf(captions))
                        val item = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(files.video)))
                            .setEffects(Effects(emptyList(), listOf(overlay))).build()
                        transform(Transformer.Builder(this), item, files.work,
                            "Could not burn in subtitles. Try Embed subtitles.") { report("Burning in subtitles", it) }
                        if (!captions.rendered) throw SourceException("No captions were drawn. Try Embed subtitles.")
                    }
                }
            }
            withContext(Dispatchers.IO) {
                val result = SubtitleVideo.inspect(files.work)
                if (kotlin.math.abs(result.durationMs - source.durationMs) > 1000 || (source.audio && !result.audio)) {
                    throw SourceException("The subtitled video is incomplete. Try the other subtitle option.")
                }
                ensureActive()
                files.complete()
            }
        } catch (error: SourceException) {
            throw error
        } catch (_: IOException) {
            throw SourceException("Could not write subtitles. Check storage and retry with the saved video.")
        } finally {
            files.work.delete()
        }
    }

    private suspend fun transfer(
        entry: DownloadEntry, resolved: EpisodeExport, output: File, directory: File,
    ): File {
        val id = entry.id
        currentCoroutineContext().ensureActive()
        if (entry.kind == DownloadKind.EPISODE) queue.rememberSource(id, resolved)
        directory.mkdirs()
        return if (entry.isMiruro || resolved.video.url.toUri().path.orEmpty().endsWith(".m3u8", true)) {
            output.parentFile?.mkdirs()
            export(resolved.video, entry, output, directory)
            output
        } else withContext(Dispatchers.IO) {
            transferMp4(resolved.video, directory) { percent, restarting ->
                val action = if (restarting) "Source changed or cannot resume. Restarting" else "Downloading video"
                withContext(Dispatchers.Main) {
                    update(id, action + percent?.let { " · $it%" }.orEmpty(), percent)
                }
            }
        }
    }

    private suspend fun export(video: ResolvedVideo, entry: DownloadEntry, file: File, directory: File) {
        val id = entry.id
        val index = VodIndex()
        val saved = queue.get(id)?.progress
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(EpisodeRepository.USER_AGENT)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(false)
            .setDefaultRequestProperties(buildMap {
                put("Referer", video.referer)
                if (!entry.isMiruro) put("Origin", video.origin)
            })
        val assets = DefaultAssetLoaderFactory(
            this,
            DefaultDecoderFactory.Builder(this).build(),
            Clock.DEFAULT,
            HlsMediaSource.Factory(HlsDataSourceFactory { type ->
                val source = http.createDataSource()
                if (type == C.DATA_TYPE_MEDIA) SegmentSource(source, directory, index) else source
            }).setPlaylistParserFactory(index),
            DataSourceBitmapLoader(this),
        )
        val item = EditedMediaItem.Builder(MediaItem.fromUri(video.url)).build()
        transform(Transformer.Builder(this).setAssetLoaderFactory(assets), item, file,
            "Video download failed. Check your connection and retry.") { current ->
            val display = exportProgress(saved, current, index.reused, index.requested)
            update(id, display.text, display.percent)
        }
    }

    private suspend fun transform(
        builder: Transformer.Builder, item: EditedMediaItem, file: File, failure: String, progress: (Int?) -> Unit,
    ) {
        val finished = CompletableDeferred<Unit>()
        val transformer = builder
            .setMuxerFactory(InAppMuxer.Factory.Builder().build())
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    finished.complete(Unit)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException,
                ) {
                    finished.completeExceptionally(SourceException(
                        "$failure (${exportException.errorCode})",
                    ))
                }
            }).build()
        try {
            transformer.start(item, file.path)
            val holder = ProgressHolder()
            while (!finished.isCompleted) {
                val current = if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE)
                    holder.progress else null
                progress(current)
                withTimeoutOrNull(1.seconds) { finished.await() }
            }
            finished.await()
        } finally {
            transformer.cancel()
        }
    }

    private suspend fun publish(file: File, fileName: String, folder: String): Uri {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/$folder/")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("Storage unavailable.")
        try {
            contentResolver.openOutputStream(uri)?.use { target ->
                file.inputStream().use { source ->
                    val buffer = ByteArray(128 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        target.write(buffer, 0, count)
                    }
                }
            } ?: throw IOException("Storage unavailable.")
            currentCoroutineContext().ensureActive()
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            if (contentResolver.update(uri, values, null, null) != 1) throw IOException("Save failed.")
            return uri
        } catch (error: Exception) {
            contentResolver.delete(uri, null, null)
            throw error
        }
    }

    private fun update(id: String, message: String, progress: Int? = null) {
        if (stopping || exports[id]?.isActive != true) return
        queue.update(id, DownloadPhase.RUNNING, message, progress)
        startForeground(NOTIFICATION_ID, notification(queue.entries.value))
    }

    private fun notification(entries: List<DownloadEntry>): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val running = entries.filter { it.phase == DownloadPhase.RUNNING }
        val builder = Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(when (running.size) {
                0 -> "Preparing downloads…"
                1 -> running.first().message
                else -> "${running.size} downloads active"
            })
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
        val details = Notification.InboxStyle()
        running.forEachIndexed { index, entry ->
            val number = index + 1
            details.addLine("$number. ${entry.label} · ${entry.message}")
            val cancel = PendingIntent.getService(
                this, 1, Intent(this, VideoDownloadService::class.java).setAction(CANCEL)
                    .setIdentifier(entry.id).putExtra(ENTRY_ID, entry.id),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val label = if (running.size == 1) "Cancel" else "Cancel $number"
            builder.addAction(Notification.Action.Builder(null, label, cancel).build())
        }
        if (running.isNotEmpty()) builder.setStyle(details)
        return builder.build()
    }

    private fun interruptDownloads(message: String) {
        stopping = true
        exports.keys.filter { queue.get(it)?.phase == DownloadPhase.RUNNING }
            .forEach { queue.update(it, DownloadPhase.INTERRUPTED, message) }
        exports.clear()
        scope.cancel()
        queue.interruptQueued()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        interruptDownloads("Android stopped the download after its background time limit. Tap Retry.")
        stopSelf()
    }

    override fun onDestroy() {
        if (!stopping && latestStart != 0) {
            interruptDownloads("Download interrupted. Tap Retry to resolve the episode again.")
        }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ENTRY_ID = "entryId"
        private const val NOTIFICATION_ID = 1
        private const val CHANNEL = "video_downloads"
        const val PAUSE = "io.github.bl1eaker.aniworld.PAUSE"
        const val CANCEL = "io.github.bl1eaker.aniworld.CANCEL"
    }
}

internal fun Exception.userMessage(): String = when (this) {
    is java.net.SocketTimeoutException -> "The source timed out. Check your connection and try again."
    is java.net.UnknownHostException -> "Could not reach the source. Check your connection."
    is javax.net.ssl.SSLException -> "Could not establish a secure connection to the source."
    is IllegalArgumentException -> message ?: "This video link is unsupported."
    is SourceException -> message ?: "The source is unavailable."
    is IOException -> "The source could not be loaded. It may be unavailable or require browser verification."
    else -> "The video could not be loaded. Try again."
}
