package io.github.bl1eaker.aniworld

import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.io.File
import java.io.FileInputStream

/** Media3 still fetches playlists and keys afresh. Only media requests pass through here. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class SegmentSource(
    private val upstream: DataSource,
    private val directory: File,
    private val index: VodIndex,
) : DataSource by upstream {
    private var local: FileInputStream? = null
    private var writer: SegmentWriter? = null
    private var eof = false
    private var spec: DataSpec? = null

    override fun open(dataSpec: DataSpec): Long {
        eof = false
        spec = dataSpec
        val request = segmentKey(dataSpec.uri.toString(), dataSpec.position, dataSpec.length)
        val target = File(directory, index.key(request))
        // Retain exact matches from downloads paused before playlist indexing was added.
        val cached = if (target.isFile) target else File(directory, request)
        if (cached.isFile) {
            local = cached.inputStream()
            index.reused = true
            return cached.length()
        }
        index.requested = true
        val length = upstream.open(dataSpec)
        writer = SegmentWriter(target, length)
        return length
    }

    override fun getUri() = if (local != null) spec?.uri else upstream.uri

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        local?.let { return it.read(buffer, offset, length) }
        val count = upstream.read(buffer, offset, length)
        if (count < 0) eof = true
        else writer?.write(buffer, offset, count)
        return count
    }

    override fun close() {
        try {
            if (local != null) local?.close() else upstream.close()
        } finally {
            local = null
            spec = null
            val pending = writer
            writer = null
            pending?.finish(eof)
        }
    }
}
