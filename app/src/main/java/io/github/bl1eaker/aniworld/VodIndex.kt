package io.github.bl1eaker.aniworld

import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.UriUtil
import androidx.media3.exoplayer.hls.playlist.DefaultHlsPlaylistParserFactory
import androidx.media3.exoplayer.hls.playlist.HlsMediaPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsMultivariantPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylist
import androidx.media3.exoplayer.hls.playlist.HlsPlaylistParserFactory
import androidx.media3.exoplayer.upstream.ParsingLoadable
import java.util.concurrent.ConcurrentHashMap

/** Per-export lookup shared by Media3's playlist loader and segment readers. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class VodIndex : HlsPlaylistParserFactory {
    private val parsers = DefaultHlsPlaylistParserFactory()
    private val keys = ConcurrentHashMap<String, String>()
    @Volatile var reused = false
    @Volatile var requested = false

    fun key(request: String) = keys[request] ?: request

    override fun createPlaylistParser() = indexed(parsers.createPlaylistParser())

    override fun createPlaylistParser(master: HlsMultivariantPlaylist, previous: HlsMediaPlaylist?) =
        indexed(parsers.createPlaylistParser(master, previous))

    private fun indexed(parser: ParsingLoadable.Parser<HlsPlaylist>) =
        ParsingLoadable.Parser<HlsPlaylist> { uri, input ->
            parser.parse(uri, input).also { if (it is HlsMediaPlaylist) register(it) }
        }

    private fun register(playlist: HlsMediaPlaylist) {
        // Keep exact keys for live streams, encryption and separate initialization data.
        if (!playlist.hasEndTag || playlist.segments.any {
                it.drmInitData != null || it.fullSegmentEncryptionKeyUri != null || it.initializationSegment != null
            }) return
        val segments = playlist.segments.map {
            VodSegment(UriUtil.resolve(playlist.baseUri, it.url), it.byteRangeOffset, it.byteRangeLength,
                it.durationUs, it.relativeDiscontinuitySequence)
        }
        keys.putAll(vodKeys(playlist.mediaSequence, segments))
    }
}
