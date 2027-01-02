package io.github.bl1eaker.aniworld

import java.util.UUID

/** Only catalogue addresses are needed. Temporary links are fetched when each job starts. */
data class EpisodeBatch(
    val seriesTitle: String,
    val episodes: List<AnimeEpisode>,
    val language: EpisodeLanguage,
    val source: CatalogueSource = CatalogueSource.ANIWORLD,
    val subtitleMode: SubtitleMode? = null,
    val subtitleBackground: SubtitleBackground = SubtitleBackground.BLACK,
) {
    internal fun newEntries(
        existing: List<DownloadEntry>, layout: SubtitleLayout = SubtitleLayout(),
    ): List<DownloadEntry> {
        require(episodes.isNotEmpty())
        require(language in source.languages)
        val mode = if (source == CatalogueSource.MIRURO) subtitleMode ?: SubtitleMode.EMBED else null
        val output = mode?.outputKey(subtitleBackground, layout)
        val skipPhases = setOf(DownloadPhase.QUEUED, DownloadPhase.RUNNING, DownloadPhase.PAUSED, DownloadPhase.COMPLETED)
        val seen = existing.asSequence()
            .filter { it.languageId == language.siteId && it.phase in skipPhases }
            .filter { it.subtitleMode?.outputKey(it.subtitleBackground, it.subtitleLayout) == output }
            .mapNotNull { it.episodeUrl?.trimEnd('/') }
            .toMutableSet()

        return episodes.mapNotNull { episode ->
            val address: String
            val fileName: String
            val folder: String
            when (source) {
                CatalogueSource.ANIWORLD -> {
                    val input = VideoInput.parse(episode.url)
                    require(input.episode)
                    address = input.url.toASCIIString().trimEnd('/')
                    fileName = input.episodeFileName(seriesTitle)
                    folder = input.episodeFolder(seriesTitle)
                }
                CatalogueSource.MIRURO -> {
                    val input = MiruroEpisode.parse(episode.url)
                    address = input.address
                    fileName = input.fileName(seriesTitle)
                    folder = input.folder(seriesTitle)
                }
                CatalogueSource.ANILIGHT -> {
                    val input = AniLightEpisode.parse(episode.url)
                    address = input.address
                    fileName = input.fileName(seriesTitle)
                    folder = input.folder(seriesTitle)
                }
            }
            if (!seen.add(address)) return@mapNotNull null
            DownloadEntry(
                id = UUID.randomUUID().toString(),
                label = "${fileName.removeSuffix(".mp4")} · ${language.label}",
                kind = DownloadKind.EPISODE,
                phase = DownloadPhase.QUEUED,
                message = "Queued",
                episodeUrl = address,
                languageId = language.siteId,
                subtitleMode = mode,
                subtitleLayout = if (mode == null) SubtitleLayout() else layout,
                subtitleBackground = if (mode == null) SubtitleBackground.BLACK else subtitleBackground,
                fileName = fileName,
                folder = folder,
            )
        }
    }
}
