package io.github.bl1eaker.aniworld

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.core.content.edit
import androidx.core.net.toUri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.IOException

data class RecoveredVideo(val uri: String, val name: String, val folder: String, val modifiedAt: Long)
data class RecoveryState(
    val connected: Boolean = false,
    val busy: Boolean = false,
    val message: String = "",
    val error: Boolean = false,
)

/** Reads only a user-selected AniWorld directory through the Storage Access Framework. */
class SavedVideoRecovery(context: Context, private val queue: DownloadQueue) {
    private val app = context.applicationContext
    private val preferences = app.getSharedPreferences("saved_video_recovery", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableState = MutableStateFlow(RecoveryState())
    val state = mutableState.asStateFlow()
    private var scanJob: Job? = null

    fun connect(tree: Uri) = scan(tree, persistGrant = true)

    fun refresh() {
        val tree = preferences.getString("tree", null)?.toUri() ?: return
        scan(tree, persistGrant = false)
    }

    private fun scan(tree: Uri, persistGrant: Boolean) {
        scanJob?.cancel()
        scanJob = scope.launch {
            mutableState.value = mutableState.value.copy(busy = true, message = "")
            try {
                if (persistGrant) {
                    require(rootName(tree).equals("AniWorld", ignoreCase = true)) {
                        "Select Movies/AniWorld."
                    }
                    val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
                    val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    try {
                        app.contentResolver.takePersistableUriPermission(tree, read or write)
                    } catch (_: SecurityException) {
                        app.contentResolver.takePersistableUriPermission(tree, read)
                    }
                    val editor = preferences.edit()
                    editor.putString("tree", tree.toString())
                    if (!editor.commit()) {
                        throw IOException("Could not remember the selected folder.")
                    }
                }
                if (app.contentResolver.persistedUriPermissions.none {
                        it.uri == tree && it.isReadPermission
                    }) throw SecurityException("Folder access expired. Select Movies/AniWorld again.")
                val videos = listVideos(tree)
                currentCoroutineContext().ensureActive()
                queue.reconcileRecovered(videos)
                mutableState.value = RecoveryState(connected = true,
                    message = "${videos.size} video${if (videos.size == 1) "" else "s"} found in Movies/AniWorld.")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                val permissionLost = error is SecurityException && !persistGrant
                if (permissionLost) {
                    preferences.edit { remove("tree") }
                    queue.reconcileRecovered(emptyList())
                }
                mutableState.value = RecoveryState(
                    connected = !permissionLost && preferences.contains("tree"),
                    error = true,
                    message = when (error) {
                        is IllegalArgumentException -> error.message ?: "Select Movies/AniWorld."
                        is SecurityException -> "Folder access expired. Select Movies/AniWorld again."
                        else -> "Could not read Movies/AniWorld. Try refreshing the folder."
                    },
                )
            }
        }
    }

    private fun rootName(tree: Uri): String {
        val root = DocumentsContract.buildDocumentUriUsingTree(tree,
            DocumentsContract.getTreeDocumentId(tree))
        return app.contentResolver.query(root,
            arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: throw IOException("The selected folder is unavailable.")
    }

    private suspend fun listVideos(tree: Uri): List<RecoveredVideo> {
        val found = mutableListOf<RecoveredVideo>()
        val visited = mutableSetOf<String>()
        val root = DocumentsContract.getTreeDocumentId(tree)
        suspend fun walk(documentId: String, folder: String, depth: Int) {
            currentCoroutineContext().ensureActive()
            if (depth > 8 || !visited.add(documentId)) return
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
            val projection = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val cursor = app.contentResolver.query(children, projection, null, null, null)
                ?: throw IOException("The selected folder is unavailable.")
            cursor.use {
                while (it.moveToNext()) {
                    currentCoroutineContext().ensureActive()
                    val id = it.getString(0) ?: continue
                    val name = it.getString(1) ?: continue
                    val mime = it.getString(2)
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        walk(id, "$folder/$name", depth + 1)
                    } else if (name.endsWith(".mp4", ignoreCase = true)) {
                        found += RecoveredVideo(
                            DocumentsContract.buildDocumentUriUsingTree(tree, id).toString(),
                            name, folder, if (it.isNull(3)) 0 else it.getLong(3))
                        if (found.size > 5_000) throw IOException("Too many videos in the selected folder.")
                    }
                }
            }
        }
        walk(root, "AniWorld", 0)
        return found.sortedBy { it.modifiedAt }
    }
}
