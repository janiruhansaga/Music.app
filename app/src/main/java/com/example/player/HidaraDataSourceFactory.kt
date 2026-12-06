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
import com.example.data.remote.OkHttpNewPipeDownloader
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException

/**
 * Builds the Media3 [DataSource.Factory] chain:
 * `CacheDataSource` (reads offline downloads & 512MB LRU audio cache first)
 *   -> `ResolvingDataSource` (resolves `hidara://yt/{videoId}` on-demand with client-matched headers)
 *   -> `DefaultDataSource` (supports both `content://` local MediaStore tracks and `https://` OkHttp streams)
 */
@OptIn(UnstableApi::class)
object HidaraDataSourceFactory {

    fun createUpstreamResolvingFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        streamExtractor: NewPipeStreamExtractor,
    ): DataSource.Factory {
        // Leave default User-Agent unset on OkHttpDataSource.Factory so each resolved DataSpec
        // can attach the exact User-Agent matching the client (ANDROID_VR, IOS, or NewPipe)
        // that generated the signed googlevideo.com stream URL.
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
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

                val headers = buildMap {
                    putAll(dataSpec.httpRequestHeaders)
                    putAll(resolved.extraHeaders)
                    put("User-Agent", resolved.userAgent ?: OkHttpNewPipeDownloader.USER_AGENT)
                    put("Accept", "*/*")
                }

                dataSpec.buildUpon()
                    .setUri(Uri.parse(resolved.audioUrl))
                    .setKey(videoId)
                    .setHttpRequestHeaders(headers)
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
