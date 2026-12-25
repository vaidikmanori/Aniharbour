package io.github.bl1eaker.aniworld

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads small preview frames from videos already saved on the device. */
class SavedVideoThumbnailLoader(context: Context) {
    private val app = context.applicationContext
    private val cache = LruCache<String, Bitmap>(32)

    suspend fun load(uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
        val key = uri.toString()
        cache.get(key)?.let { return@withContext it }
        val image = try {
            app.contentResolver.loadThumbnail(uri, Size(224, 128), null)
        } catch (_: Exception) {
            null
        } ?: try {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(app, uri)
                retriever.getScaledFrameAtTime(-1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    224, 128)
            } finally {
                retriever.release()
            }
        } catch (_: Exception) {
            null
        }
        image?.also { cache.put(key, it) }
    }
}
