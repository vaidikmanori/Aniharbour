package io.github.bl1eaker.aniworld

/** Short-lived input to Media3. Only the catalogue entry belongs in the queue. */
internal class EpisodeExport(
    val video: ResolvedVideo, val fileName: String, val folder: String, val captions: String? = null,
)

internal suspend fun DownloadEntry.resolveForExport(
    supplied: EpisodeChoice?,
    aniLight: AniLightRepository = AniLightRepository(),
    aniWorld: EpisodeRepository = EpisodeRepository(),
    miruro: MiruroRepository = MiruroRepository(),
): EpisodeExport {
    val address = episodeUrl ?: throw SourceException("The episode link is unavailable.")
    if (isMiruro) {
        require(languageId == EpisodeLanguage.ENGLISH_SUB.siteId && subtitleMode != null) {
            "Choose English subtitles for this Miruro release."
        }
        val (video, captions) = miruro.resolve(MiruroEpisode.parse(address))
        return EpisodeExport(video, requireNotNull(fileName), requireNotNull(folder), captions)
    }
    if (isAniLight) {
        val episode = AniLightEpisode.parse(address)
        val language = CatalogueSource.ANILIGHT.languages.firstOrNull { it.siteId == languageId }
            ?: throw SourceException("Choose an English version in Browse.")
        return EpisodeExport(
            aniLight.resolve(episode, language),
            fileName ?: episode.fileName(null),
            folder ?: episode.folder(null),
        )
    }

    val episode = VideoInput.parse(address)
    val choice = supplied ?: aniWorld.choices(episode).firstOrNull {
        it.language?.siteId == languageId
    } ?: throw SourceException("That language is unavailable. Choose another language in Browse.")
    return EpisodeExport(
        aniWorld.resolve(choice),
        fileName ?: episode.episodeFileName(choice.seriesTitle),
        folder ?: episode.episodeFolder(choice.seriesTitle),
    )
}
