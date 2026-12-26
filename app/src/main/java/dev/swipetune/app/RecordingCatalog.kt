package dev.swipetune.app

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Catalog IDs, library membership and mutations belong to the provider.
 *  Only local recording evidence crosses this boundary. */
internal interface RecordingCatalog<T> {
    suspend fun byIsrc(code: String): List<T>
    suspend fun search(query: String): List<T>
}

internal data class CatalogMatches<T>(val choices: List<T>, val code: String? = null)

internal suspend fun <T> RecordingCatalog<T>.matches(
    recording: RecordingIdentity,
    manualQuery: String? = null,
    stillOpen: () -> Boolean = { true },
): CatalogMatches<T> {
    if (manualQuery == null) {
        for (code in recording.isrcs.mapNotNull(::isrc).distinct().take(3)) {
            currentCoroutineContext().ensureActive()
            if (!stillOpen()) return CatalogMatches(emptyList())
            val hits = byIsrc(code)
            if (hits.isNotEmpty()) return CatalogMatches(hits, code)
        }
    }
    currentCoroutineContext().ensureActive()
    if (!stillOpen()) return CatalogMatches(emptyList())
    return CatalogMatches(search(manualQuery ?: recording.query))
}
