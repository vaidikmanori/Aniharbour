package io.github.bl1eaker.aniworld

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class LookupState(
    val input: String = "",
    val busy: Boolean = false,
    val message: String = "",
    val choices: List<EpisodeChoice> = emptyList(),
    val selectedChoice: EpisodeChoice? = null,
)

data class BrowseState(
    val query: String = "",
    val busy: Boolean = false,
    val message: String = "",
    val results: List<AnimeTitle> = emptyList(),
    val title: AnimeTitle? = null,
    val seasons: List<AnimeSeason> = emptyList(),
    val season: AnimeSeason? = null,
    val episodes: List<AnimeEpisode> = emptyList(),
    val selectedEpisode: AnimeEpisode? = null,
    val checkedUrls: Set<String> = emptySet(),
    val source: CatalogueSource = CatalogueSource.ANIWORLD,
) {
    fun forSource(next: CatalogueSource) = BrowseState(query = query, source = next)

    fun batchLanguages() = source.languages.filter { language ->
        episodes.any { it.url in checkedUrls && it.languages?.contains(language) != false }
    }

    fun batch(language: EpisodeLanguage) = EpisodeBatch(
        requireNotNull(title).name, episodes.filter { it.url in checkedUrls }, language, source,
    )
}

class DownloadViewModel : ViewModel() {
    private val aniWorld = CatalogueRepository()
    private val aniLight = AniLightRepository()
    private val catalogue: AnimeCatalogue
        get() = when (mutableBrowse.value.source) {
            CatalogueSource.ANIWORLD -> aniWorld
            CatalogueSource.ANILIGHT -> aniLight
        }
    private var browseJob: Job? = null
    private var lookupJob: Job? = null
    // Keep a pasted link in memory while a catalogue episode uses the language dialog.
    private var linkDraft = ""
    private val mutableState = MutableStateFlow(LookupState())
    val state = mutableState.asStateFlow()
    private val mutableBrowse = MutableStateFlow(BrowseState())
    val browse = mutableBrowse.asStateFlow()

    fun editQuery(value: String) {
        browseJob?.cancel()
        mutableBrowse.value = BrowseState(query = value, source = mutableBrowse.value.source)
    }

    fun switchSource(source: CatalogueSource) {
        val previous = mutableBrowse.value
        if (previous.source == source) return
        browseJob?.cancel()
        if (previous.selectedEpisode != null) changeEpisode()
        mutableBrowse.value = previous.forSource(source)
        if (previous.query.trim().length in 2..100) search()
    }

    fun search() {
        val state = mutableBrowse.value
        val request = state.forSource(state.source)
        val repository = catalogue
        browseJob?.cancel()
        mutableBrowse.value = request.copy(busy = true)
        browseJob = viewModelScope.launch {
            try {
                val results = repository.search(request.query)
                mutableBrowse.value = request.copy(results = results,
                    message = if (results.isEmpty()) "No titles found. Try another name." else "")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableBrowse.value = request.copy(message = error.userMessage())
            }
        }
    }

    fun openTitle(title: AnimeTitle) {
        val previous = mutableBrowse.value
        browseJob?.cancel()
        mutableBrowse.value = previous.copy(busy = true, message = "", title = title,
            seasons = emptyList(), season = null, episodes = emptyList(),
            selectedEpisode = null, checkedUrls = emptySet())
        browseJob = viewModelScope.launch {
            try {
                val detail = catalogue.title(title)
                mutableBrowse.value = mutableBrowse.value.copy(busy = false,
                    title = detail.title, seasons = detail.seasons)
                detail.seasons.firstOrNull()?.let(::openSeason)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableBrowse.value = mutableBrowse.value.copy(busy = false,
                    message = error.userMessage())
            }
        }
    }

    fun openSeason(season: AnimeSeason) {
        browseJob?.cancel()
        mutableBrowse.value = mutableBrowse.value.copy(busy = true, message = "",
            season = season, episodes = emptyList(), selectedEpisode = null, checkedUrls = emptySet())
        browseJob = viewModelScope.launch {
            try {
                val episodes = catalogue.episodes(season)
                mutableBrowse.value = mutableBrowse.value.copy(busy = false, episodes = episodes,
                    message = if (episodes.isEmpty()) "No episodes found in this season." else "")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableBrowse.value = mutableBrowse.value.copy(busy = false,
                    message = error.userMessage())
            }
        }
    }

    fun backToResults() {
        browseJob?.cancel()
        mutableBrowse.value = mutableBrowse.value.copy(busy = false, message = "",
            title = null, seasons = emptyList(), season = null, episodes = emptyList(),
            selectedEpisode = null, checkedUrls = emptySet())
    }

    fun checkEpisodes(urls: Set<String>) {
        mutableBrowse.value = mutableBrowse.value.copy(checkedUrls = urls)
    }

    fun chooseEpisode(episode: AnimeEpisode) {
        val state = mutableBrowse.value
        if (episode !in state.episodes) return
        mutableBrowse.value = state.copy(selectedEpisode = episode, checkedUrls = emptySet())
        if (state.source == CatalogueSource.ANILIGHT) {
            lookupJob?.cancel()
            val choices = state.source.languages.filter { episode.languages?.contains(it) != false }
                .map { EpisodeChoice(it.label, episode.url, state.source.label, it, state.title?.name) }
            mutableState.value = LookupState(episode.url, choices = choices,
                message = if (choices.isEmpty()) "No English versions on AniLight." else "")
        } else loadUrl(episode.url, state.title?.name)
    }

    fun changeEpisode() {
        mutableBrowse.value = mutableBrowse.value.copy(selectedEpisode = null, checkedUrls = emptySet())
        edit(linkDraft)
    }

    fun edit(value: String) {
        lookupJob?.cancel()
        linkDraft = value
        mutableState.value = LookupState(input = value)
    }

    fun select(choice: EpisodeChoice) {
        val current = mutableState.value
        if (!current.busy && choice in current.choices) {
            mutableState.value = current.copy(selectedChoice = choice)
        }
    }

    fun load() {
        loadUrl(mutableState.value.input)
    }

    private fun loadUrl(input: String, seriesTitle: String? = null) {
        lookupJob?.cancel()
        mutableState.value = LookupState(input, busy = true, message = "Loading video options…")
        lookupJob = viewModelScope.launch {
            try {
                val choices = EpisodeRepository().choices(VideoInput.parse(input)).map {
                    if (seriesTitle == null) it else it.copy(seriesTitle = seriesTitle)
                }
                mutableState.value = LookupState(
                    input,
                    choices = choices,
                    selectedChoice = choices.singleOrNull()?.takeIf { it.language == null },
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                mutableState.value = LookupState(input, message = error.userMessage())
            }
        }
    }
}
