package com.example.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.data.remote.NewPipeStreamExtractor
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Builds the Media3 [DataSource.Factory] chain:
 * `CacheDataSource` (reads offline downloads & 256MB LRU audio cache first)
 *   -> `ResolvingDataSource` (resolves `hidara://yt/{videoId}` on-demand via NewPipe Extractor)
 *   -> `DefaultDataSource` (supports both `content://` local MediaStore tracks and `https://` OkHttp streams)
 */
@OptIn(UnstableApi::class)
object HidaraDataSourceFactory {

    fun createUpstreamResolvingFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        streamExtractor: NewPipeStreamExtractor,
    ): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
            .setUserAgent(
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36",
            )
        val defaultFactory = DefaultDataSource.Factory(context, httpFactory)

        return ResolvingDataSource.Factory(defaultFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == "hidara" && uri.host == "yt") {
                val videoId = uri.lastPathSegment
                    ?: throw IOException("Missing YouTube videoId in URI: $uri")
                val resolved = try {
                    runBlocking { streamExtractor.extractBestAudioStream(videoId) }
                } catch (e: Exception) {
                    streamExtractor.invalidateCache(videoId)
                    throw IOException("Failed to extract audio stream for $videoId: ${e.message}", e)
                }
                dataSpec.buildUpon()
                    .setUri(Uri.parse(resolved.audioUrl))
                    .setKey(videoId)
                    .build()
            } else {
                dataSpec
            }
        }
    }

    fun createCacheDataSourceFactory(
        cache: Cache,
        upstreamFactory: DataSource.Factory,
    ): CacheDataSource.Factory {
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }
}
