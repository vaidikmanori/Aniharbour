package io.github.bl1eaker.aniworld

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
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
    val results: SearchResults = SearchResults(),
    val title: AnimeTitle? = null,
    val seasons: List<AnimeSeason> = emptyList(),
    val season: AnimeSeason? = null,
    val episodes: List<AnimeEpisode> = emptyList(),
    val selectedEpisode: AnimeEpisode? = null,
    val checkedUrls: Set<String> = emptySet(),
    val source: CatalogueSource = CatalogueSource.ANIWORLD,
    val verificationPage: String? = null,
) {
    val sourceFilter get() = results.filter
    val searchSources get() = sourceFilter?.let { listOf(it) } ?: CatalogueSource.entries

    fun forSource(next: CatalogueSource?) = BrowseState(
        query = query, results = results.copy(filter = next),
    )

    fun open(result: CatalogueResult) = copy(
        source = result.source, title = result.title, busy = true, message = "", verificationPage = null,
        seasons = emptyList(), season = null, episodes = emptyList(),
        selectedEpisode = null, checkedUrls = emptySet(),
    )

    fun batchLanguages() = source.languages.filter { language ->
        episodes.any { it.url in checkedUrls && it.languages?.contains(language) != false }
    }

    fun batch(language: EpisodeLanguage) = EpisodeBatch(
        requireNotNull(title).name, episodes.filter { it.url in checkedUrls }, language, source,
    )
}

class DownloadViewModel(
    private val aniWorld: AnimeCatalogue = CatalogueRepository(),
    private val aniLight: AnimeCatalogue = AniLightRepository(),
    private val miruro: AnimeCatalogue = MiruroRepository(),
) : ViewModel() {
    private fun catalogue(source: CatalogueSource): AnimeCatalogue = when (source) {
        CatalogueSource.ANIWORLD -> aniWorld
        CatalogueSource.ANILIGHT -> aniLight
        CatalogueSource.MIRURO -> miruro
    }
    private val searchJobs = mutableListOf<Job>()
    private var browseJob: Job? = null
    private var lookupJob: Job? = null
    // Keep a pasted link in memory while a catalogue episode uses the language dialog.
    private var linkDraft = ""
    private val mutableState = MutableStateFlow(LookupState())
    val state = mutableState.asStateFlow()
    private val mutableBrowse = MutableStateFlow(BrowseState())
    val browse = mutableBrowse.asStateFlow()

    private fun cancelSearch() {
        searchJobs.forEach { it.cancel() }
        searchJobs.clear()
    }

    fun editQuery(value: String) {
        val state = mutableBrowse.value
        cancelSearch()
        browseJob?.cancel()
        mutableBrowse.value = BrowseState(query = value, results = SearchResults(filter = state.sourceFilter))
    }

    fun switchSource(source: CatalogueSource?) {
        val previous = mutableBrowse.value
        if (previous.sourceFilter == source) return
        browseJob?.cancel()
        if (previous.selectedEpisode != null) changeEpisode()
        val next = previous.forSource(source)
        mutableBrowse.value = next
        if (next.results.responses.isNotEmpty()) requestMissingSources()
    }

    fun search() {
        val state = mutableBrowse.value
        if (state.query.trim().length !in 2..100) return
        cancelSearch()
        mutableBrowse.value = state.copy(results = SearchResults(filter = state.sourceFilter))
        requestMissingSources()
    }

    private fun requestMissingSources() {
        val state = mutableBrowse.value
        val previous = state.results.responses
        val missing = state.searchSources.filter { source -> previous.none { it.source == source } }
        if (missing.isEmpty()) return
        val pending = previous + missing.map { SourceResults(it, loading = true) }
        mutableBrowse.value = state.copy(results = state.results.copy(responses = pending))
        searchJobs += viewModelScope.launch {
            searchCatalogues(state.query, missing, ::catalogue).collect { response ->
                ensureActive()
                val current = mutableBrowse.value
                val updated = current.results.responses.map { old ->
                    response.responses.firstOrNull { it.source == old.source } ?: old
                }.sortedBy { it.source.ordinal }
                mutableBrowse.value = current.copy(results = current.results.copy(responses = updated))
            }
        }
    }

    fun openTitle(result: CatalogueResult) {
        val previous = mutableBrowse.value
        if (result !in previous.results.items) return
        browseJob?.cancel()
        mutableBrowse.value = previous.open(result)
        browseJob = viewModelScope.launch {
            try {
                val detail = catalogue(result.source).title(result.title)
                ensureActive()
                mutableBrowse.value = mutableBrowse.value.copy(busy = false,
                    title = detail.title, seasons = detail.seasons)
                detail.seasons.firstOrNull()?.let(::openSeason)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                mutableBrowse.value = mutableBrowse.value.browseFailure(error)
            }
        }
    }

    fun retryAniLight() {
        val state = mutableBrowse.value
        val title = state.title ?: return
        if (state.busy || state.verificationPage == null || state.source != CatalogueSource.ANILIGHT) return
        // A resolved release already has a slug. Only the episode request needs repeating.
        if (state.season != null) openSeason(state.season)
        else openTitle(CatalogueResult(title, state.source))
    }

    fun openSeason(season: AnimeSeason) {
        browseJob?.cancel()
        mutableBrowse.value = mutableBrowse.value.copy(busy = true, message = "", verificationPage = null,
            season = season, episodes = emptyList(), selectedEpisode = null, checkedUrls = emptySet())
        browseJob = viewModelScope.launch {
            try {
                val episodes = catalogue(mutableBrowse.value.source).episodes(season)
                ensureActive()
                mutableBrowse.value = mutableBrowse.value.copy(busy = false, episodes = episodes,
                    message = if (episodes.isEmpty()) "No episodes found in this season." else "")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                ensureActive()
                mutableBrowse.value = mutableBrowse.value.browseFailure(error)
            }
        }
    }

    fun backToResults() {
        browseJob?.cancel()
        mutableBrowse.value = mutableBrowse.value.copy(busy = false, message = "", verificationPage = null,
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
        if (state.source != CatalogueSource.ANIWORLD) {
            lookupJob?.cancel()
            val choices = state.source.languages.filter { episode.languages?.contains(it) != false }
                .map { EpisodeChoice(it.label, episode.url, state.source.label, it, state.title?.name) }
            mutableState.value = LookupState(episode.url, choices = choices,
                selectedChoice = choices.singleOrNull()?.takeIf { state.source == CatalogueSource.MIRURO },
                message = if (choices.isEmpty()) "No English versions on ${state.source.label}." else "")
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
