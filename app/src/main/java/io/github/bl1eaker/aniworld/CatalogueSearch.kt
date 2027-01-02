package io.github.bl1eaker.aniworld

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow

data class CatalogueResult(val title: AnimeTitle, val source: CatalogueSource)

data class SourceResults(
    val source: CatalogueSource,
    val titles: List<AnimeTitle> = emptyList(),
    val error: String = "",
    val loading: Boolean = false,
)

/** Keep each response so narrowing a search also filters errors and loading indicators. */
data class SearchResults(
    val responses: List<SourceResults> = emptyList(),
    val filter: CatalogueSource? = null,
) {
    private val visible = responses.filter { filter == null || it.source == filter }
    val busy = visible.any { it.loading }
    // Interleave by rank so a long catalogue never buries the other source's top matches.
    val items = buildList {
        repeat(visible.maxOfOrNull { it.titles.size } ?: 0) { index ->
            for ((source, titles) in visible) {
                titles.getOrNull(index)?.let { add(CatalogueResult(it, source)) }
            }
        }
    }
    private val errors = visible.filter { it.error.isNotEmpty() }.joinToString("\n") {
        if (visible.size == 1) it.error else "${it.source.label} · ${it.error}"
    }
    val message = if (visible.isNotEmpty() && !busy && items.isEmpty() && errors.isEmpty())
        "No titles found. Try another name." else errors
}

/** Each source can finish independently, including while a result is open. */
internal fun searchCatalogues(
    query: String,
    sources: List<CatalogueSource>,
    catalogue: (CatalogueSource) -> AnimeCatalogue,
): Flow<SearchResults> {
    val requests = sources.map { source ->
        flow {
            emit(SourceResults(source, loading = true))
            val response = try {
                SourceResults(source, catalogue(source).search(query))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                SourceResults(source, error = error.userMessage())
            }
            emit(response)
        }
    }
    return combine(requests) { SearchResults(it.toList()) }
}
