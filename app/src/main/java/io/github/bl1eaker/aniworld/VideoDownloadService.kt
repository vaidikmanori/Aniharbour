package io.github.bl1eaker.aniworld

import android.app.DownloadManager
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
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.Clock
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultAssetLoaderFactory
import androidx.media3.transformer.DefaultDecoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
        if (intent?.action == CANCEL) {
            if (id != null) {
                exports.remove(id)?.cancel()
                pendingChoices.remove(id)
                queue.cancel(id)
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
            val supplied = pendingChoices.remove(entry.id)
            if (entry.kind == DownloadKind.DIRECT) {
                // The enqueue and the intent carrying the direct URL can arrive separately.
                if (supplied == null) break
                try {
                    val downloadId = enqueueDirect(supplied.url)
                    queue.update(entry.id, DownloadPhase.RUNNING,
                        "Android is downloading the video…", managerId = downloadId)
                } catch (_: RuntimeException) {
                    queue.update(entry.id, DownloadPhase.FAILED, "Download failed. Paste the MP4 link again.")
                }
            } else {
                queue.update(entry.id, DownloadPhase.RUNNING, "Finding the video…")
                exports[entry.id] = scope.launch { downloadEpisode(entry, supplied) }
            }
        }
        val entries = queue.entries.value
        if (exports.isEmpty() && entries.none { it.phase == DownloadPhase.QUEUED }) {
            // Android owns any remaining direct requests and can finish them without this service.
            if (stopSelfResult(latestStart)) {
                latestStart = 0
                stopForeground(STOP_FOREGROUND_REMOVE)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification(entries))
        }
    }

    private suspend fun downloadEpisode(entry: DownloadEntry, supplied: EpisodeChoice?) {
        val id = entry.id
        val file = File(filesDir, "video-transfer/${UUID.randomUUID()}.mp4")
        var published: Uri? = null
        try {
            val resolved = entry.resolveForExport(supplied)
            file.parentFile?.mkdirs()
            export(resolved.video, id, file)
            update(id, "Saving video…")
            try {
                // Capture the URI even if cancellation happens on the return to the main thread.
                withContext(Dispatchers.IO) { published = publish(file, resolved.fileName, resolved.folder) }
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
            queue.update(id, DownloadPhase.FAILED, error.userMessage())
        } finally {
            published?.let { runCatching { contentResolver.delete(it, null, null) } }
            file.delete()
            if (exports.remove(id, currentCoroutineContext().job)) schedule()
        }
    }

    private fun enqueueDirect(url: String): Long {
        val request = DownloadManager.Request(url.toUri())
            .setTitle(getString(R.string.app_name))
            .setMimeType("video/mp4")
            .setDestinationInExternalPublicDir(
                Environment.DIRECTORY_MOVIES, "AniWorld/Other/${getString(R.string.app_name)}-${UUID.randomUUID()}.mp4",
            )
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
        return getSystemService(DownloadManager::class.java).enqueue(request)
    }

    private suspend fun export(video: ResolvedVideo, id: String, file: File) {
        val finished = CompletableDeferred<Unit>()
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent(EpisodeRepository.USER_AGENT)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
            .setAllowCrossProtocolRedirects(false)
            .setDefaultRequestProperties(mapOf("Referer" to video.referer, "Origin" to video.origin))
        val assets = DefaultAssetLoaderFactory(
            this,
            DefaultDecoderFactory.Builder(this).build(),
            Clock.DEFAULT,
            DefaultMediaSourceFactory(this).setDataSourceFactory(http),
            DataSourceBitmapLoader(this),
        )
        val transformer = Transformer.Builder(this)
            .setAssetLoaderFactory(assets)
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
                        "Video download failed (${exportException.errorCode}). Check your connection and retry.",
                    ))
                }
            }).build()
        try {
            transformer.start(EditedMediaItem.Builder(MediaItem.fromUri(video.url)).build(), file.path)
            update(id, "Downloading video…")
            val holder = ProgressHolder()
            while (!finished.isCompleted) {
                if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                    update(id, "Downloading video · ${holder.progress}%", holder.progress)
                }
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
        if (stopping || id !in exports) return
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
            details.addLine("$number. ${entry.label} · ${entry.progress?.let { "$it%" } ?: entry.message}")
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
        exports.keys.forEach { queue.update(it, DownloadPhase.INTERRUPTED, message) }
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
