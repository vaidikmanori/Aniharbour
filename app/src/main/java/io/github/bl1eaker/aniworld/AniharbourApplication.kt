@file:OptIn(coil.annotation.ExperimentalCoilApi::class)

package io.github.bl1eaker.aniworld

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.intercept.Interceptor
import coil.memory.MemoryCache
import coil.network.HttpException
import coil.request.ImageResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import java.io.IOException
import java.util.concurrent.TimeUnit

internal const val POSTER_CACHE_MIB = 100

class AniharbourApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        val cache = DiskCache.Builder().directory(cacheDir.resolve("anime_posters"))
            .maxSizeBytes(POSTER_CACHE_MIB * 1024L * 1024).build()
        return ImageLoader.Builder(this)
            .memoryCache { MemoryCache.Builder(this).maxSizeBytes(16 * 1024 * 1024).build() }
            .diskCache(cache)
            .okHttpClient {
                OkHttpClient.Builder().followRedirects(false)
                    .addInterceptor { chain ->
                        val response = chain.proceed(chain.request())
                        // Coil persists HTTP headers alongside the image. Discard site cookies.
                        val clean = response.newBuilder().removeHeader("Set-Cookie")
                        if (response.isSuccessful && response.header("Cache-Control") == null &&
                            response.header("Expires") == null && response.header("Pragma") == null) {
                            clean.header("Cache-Control", "max-age=${TimeUnit.DAYS.toSeconds(30)}")
                        }
                        clean.build()
                    }.build()
            }
            .components { add(PosterInterceptor(cache)) }
            .build()
    }
}

/** Resolve artwork only for rows composed by the lazy list. No provider or episode URLs are cached. */
private class PosterInterceptor(private val cache: DiskCache) : Interceptor {
    private val lookups = Semaphore(2)

    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val title = chain.request.data as? AnimeTitle ?: return chain.proceed(chain.request)
        val url = title.posterUrl ?: resolve(title.url) ?: throw IOException("No poster available.")
        try {
            return chain.proceed(chain.request.newBuilder().data(url).build())
        } catch (error: HttpException) {
            // A removed cover may have been replaced. Rediscover its URL on the next visit.
            if (title.posterUrl == null && error.response.code in listOf(404, 410)) {
                withContext(Dispatchers.IO) { cache.remove("cover:${title.url}") }
            }
            throw error
        }
    }

    private suspend fun resolve(title: String): String? = withContext(Dispatchers.IO) {
        if (!aniWorldTitle.matches(title)) return@withContext null
        val key = "cover:$title"
        val cached = runCatching {
            cache.openSnapshot(key)?.use { cachedPoster(it.data.toFile().readText(), System.currentTimeMillis()) }
        }.getOrNull()
        if (cached != null) return@withContext cached

        // Skip rows that scroll past quickly. Keep full title pages and session data out of disk storage.
        delay(120)
        lookups.withPermit {
            ensureActive()
            val (page, html) = EpisodeRepository().fetch(title.replace("/stream/", "/"))
            ensureActive()
            val poster = titlePoster(Jsoup.parse(html, page)) ?: return@withPermit null
            ensureActive()
            runCatching {
                cache.openEditor(key)?.let { editor ->
                    try {
                        editor.data.toFile().writeText("${System.currentTimeMillis()}\n$poster")
                        editor.commit()
                    } catch (error: IOException) {
                        editor.abort()
                        throw error
                    }
                }
            }
            poster
        }
    }
}

internal class PosterCache(private val loader: ImageLoader) {
    suspend fun size() = withContext(Dispatchers.IO) { loader.diskCache?.size ?: 0L }

    suspend fun clear() = withContext(Dispatchers.IO) {
        loader.memoryCache?.clear()
        loader.diskCache?.clear()
    }
}
