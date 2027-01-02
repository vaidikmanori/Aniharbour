package io.github.bl1eaker.aniworld

import io.github.bl1eaker.aniworld.ui.AniharbourScreen
import io.github.bl1eaker.aniworld.ui.AniharbourTheme
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.core.content.edit
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.imageLoader
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val queue by lazy { DownloadQueue.get(this) }
    private val thumbnails by lazy { SavedVideoThumbnailLoader(this) }
    private val recovery by lazy { SavedVideoRecovery(this, queue) }
    private val posterCache by lazy { PosterCache(imageLoader) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val chooseDownloadFolder = registerForActivityResult(
            ActivityResultContracts.OpenDocumentTree(),
        ) { uri -> uri?.let(recovery::connect) }
        val settings = getSharedPreferences("browse_settings", MODE_PRIVATE)
        setContent {
            val model = viewModel {
                DownloadViewModel(settings.getBoolean("unified_search", false))
            }
            val lookup by model.state.collectAsState()
            val browse by model.browse.collectAsState()
            val downloads by queue.entries.collectAsState()
            val subtitleSettings by queue.subtitleSettings.collectAsState()
            val parallel by queue.parallelDownloads.collectAsState()
            val recoveryState by recovery.state.collectAsState()
            AniharbourTheme {
                AniharbourScreen(
                    lookup, browse, downloads, recoveryState, model::edit, model::load, model::select,
                    model::editQuery, model::search, model::switchSource, model::openTitle, model::openSeason,
                    { openAniLight(model.browse.value) }, model::retryAniLight,
                    model::backToResults, model::chooseEpisode, model::changeEpisode,
                    model::checkEpisodes, ::downloadBatch, ::downloadVideo, ::cancelDownload, ::pauseDownload, ::retryDownload,
                    ::removeStopped, ::openVideo, ::shareVideo, ::deleteVideo,
                    { chooseDownloadFolder.launch(null) }, recovery::refresh, thumbnails::load,
                    parallel, queue::setParallelDownloads, posterCache, subtitleSettings, queue::setSubtitleSettings,
                    setUnifiedSearch = { enabled ->
                        settings.edit { putBoolean("unified_search", enabled) }
                        model.setUnifiedSearch(enabled)
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        recovery.refresh()
    }

    private fun openAniLight(state: BrowseState) {
        val page = state.verificationPage ?: return
        val title = state.title ?: return
        startActivity(Intent(this, AniLightBrowserActivity::class.java)
            .putExtra(Intent.EXTRA_TITLE, title.name)
            .putExtra(Intent.EXTRA_TEXT, page))
    }

    private fun downloadBatch(batch: EpisodeBatch): Boolean {
        val entries = try {
            queue.enqueue(batch)
        } catch (_: Exception) {
            queueError()
            return false
        }
        val skipped = batch.episodes.size - entries.size
        if (skipped > 0) {
            Toast.makeText(this, "Added ${entries.size}. Skipped $skipped already queued or saved.",
                Toast.LENGTH_LONG).show()
        }
        if (entries.isEmpty()) return false
        startDownloads(entries.mapTo(mutableSetOf()) { it.id })
        return true
    }

    private fun queueError() {
        Toast.makeText(this, "Could not save the download queue. Try again.", Toast.LENGTH_LONG).show()
    }

    private fun downloadVideo(choice: EpisodeChoice, input: String, label: String): Boolean {
        val entry = try {
            queue.enqueue(choice, input, label)
        } catch (_: Exception) {
            queueError()
            return false
        }
        startDownloads(setOf(entry.id), choice.takeUnless { entry.isAniLight || entry.isMiruro || entry.kind == DownloadKind.DIRECT })
        return true
    }

    private fun startDownloads(ids: Set<String>, choice: EpisodeChoice? = null) {
        val intent = Intent(this, VideoDownloadService::class.java)
        if (choice != null) {
            intent.putExtra(VideoDownloadService.ENTRY_ID, ids.single())
                .putExtra("url", choice.url)
                .putExtra("provider", choice.provider)
        }
        try {
            startForegroundService(intent)
        } catch (_: RuntimeException) {
            try {
                queue.failToStart(ids)
            } catch (_: Exception) {
                queueError()
            }
        }
    }

    private fun cancelDownload(id: String) {
        startService(Intent(this, VideoDownloadService::class.java)
            .setAction(VideoDownloadService.CANCEL)
            .putExtra(VideoDownloadService.ENTRY_ID, id))
    }

    private fun pauseDownload(id: String) {
        startService(Intent(this, VideoDownloadService::class.java)
            .setAction(VideoDownloadService.PAUSE)
            .putExtra(VideoDownloadService.ENTRY_ID, id))
    }

    private fun retryDownload(id: String, link: String?, mode: SubtitleMode?): Boolean {
        try {
            if (!queue.retry(id, link, mode)) return false
            startDownloads(setOf(id))
        } catch (_: IOException) {
            queueError()
        }
        return true
    }

    private fun removeStopped(ids: Set<String>) {
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { queue.removeStopped(ids) }
            } catch (_: IOException) {
                queueError()
            }
        }
    }

    private fun openVideo(uri: Uri) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "video/mp4")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
            )
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Install a video player to open the saved video.", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Video access expired. Select Movies/AniWorld again.", Toast.LENGTH_LONG).show()
        }
    }

    private fun shareVideo(uri: Uri) {
        try {
            startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }, "Send video"))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "No app can receive this video.", Toast.LENGTH_LONG).show()
        } catch (_: SecurityException) {
            Toast.makeText(this, "Video access expired. Select Movies/AniWorld again.", Toast.LENGTH_LONG).show()
        }
    }

    private fun deleteVideo(id: String) {
        val deleted = runCatching { queue.deleteCompleted(id) }.getOrDefault(false)
        Toast.makeText(this, if (deleted) "Video deleted." else
            "Could not delete the video. Check Movies/AniWorld.", Toast.LENGTH_LONG).show()
    }
}
