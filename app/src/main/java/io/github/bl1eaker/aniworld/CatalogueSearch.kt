package io.github.bl1eaker.aniworld

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow

data class CatalogueResult(val title: AnimeTitle, val source: CatalogueSource)

data class SearchResults(
    val items: List<CatalogueResult> = emptyList(),
    val busy: Boolean = false,
    val message: String = "",
)

private data class SourceResults(
    val source: CatalogueSource,
    val titles: List<AnimeTitle> = emptyList(),
    val error: String = "",
    val loading: Boolean = false,
)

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
    return combine(requests) { responses ->
        val busy = responses.any { it.loading }
        // Interleave by rank so a long catalogue never buries the other source's top matches.
        val items = buildList {
            repeat(responses.maxOf { it.titles.size }) { index ->
                for ((source, titles) in responses) {
                    titles.getOrNull(index)?.let { add(CatalogueResult(it, source)) }
                }
            }
        }
        val errors = responses.filter { it.error.isNotEmpty() }.joinToString("\n") {
            if (sources.size == 1) it.error else "${it.source.label} · ${it.error}"
        }
        val message = if (!busy && items.isEmpty() && errors.isEmpty())
            "No titles found. Try another name." else errors
        SearchResults(items, busy, message)
    }
}
