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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.atomic.AtomicLong

/**
 * Builds the Media3 [DataSource.Factory] chain:
 * `CacheDataSource` (reads offline downloads & 512MB LRU audio cache first)
 *   -> `ResolvingDataSource` (resolves `jhmusic://yt/{videoId}` using official NewPipe
 *      `YoutubeHttpDataSource` protocol: `POST {0x78, 0}`, `&rn=`, `TE: trailers`,
 *      `Sec-Fetch-*` for WEB, and `getVisionOsUserAgent(null)` for VISIONOS)
 *   -> `DefaultDataSource` (supports both `content://` local MediaStore tracks and `https://` OkHttp streams)
 */
@OptIn(UnstableApi::class)
object JHMusicDataSourceFactory {

    private val requestNumberCounter = AtomicLong(0L)

    fun createUpstreamResolvingFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        streamExtractor: NewPipeStreamExtractor,
    ): DataSource.Factory {
        // Leave default User-Agent unset so every resolved DataSpec sends the exact User-Agent
        // matching the client (VISIONOS, WEB Firefox ESR 153, or ANDROID_VR).
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
        val defaultFactory = DefaultDataSource.Factory(context, httpFactory)

        return ResolvingDataSource.Factory(defaultFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == "jhmusic" && uri.host == "yt") {
                val videoId = uri.lastPathSegment
                    ?: throw IOException("Missing YouTube videoId in URI: $uri")
                val resolved = try {
                    runBlocking { streamExtractor.extractBestAudioStream(videoId) }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    streamExtractor.invalidateCache(videoId)
                    throw IOException("Failed to extract audio stream for $videoId: ${e.message}", e)
                }

                val rawUrl = resolved.audioUrl
                val isVideoPlaybackUrl = runCatching {
                    Uri.parse(rawUrl).path?.startsWith("/videoplayback") == true
                }.getOrDefault(false)

                val finalUrl = if (isVideoPlaybackUrl && !rawUrl.contains("&rn=")) {
                    "$rawUrl&rn=${requestNumberCounter.getAndIncrement()}"
                } else {
                    rawUrl
                }

                val headers = buildMap {
                    putAll(dataSpec.httpRequestHeaders)
                    putAll(resolved.extraHeaders)
                    put("User-Agent", resolved.userAgent ?: OkHttpNewPipeDownloader.USER_AGENT)
                    put("Accept", "*/*")
                    if (isVideoPlaybackUrl) {
                        put("TE", "trailers")
                    }
                }

                val builder = dataSpec.buildUpon()
                    .setUri(Uri.parse(finalUrl))
                    .setKey(videoId)
                    .setHttpRequestHeaders(headers)

                // Official NewPipe YoutubeHttpDataSource sends POST with 2-byte body {0x78, 0}
                // on /videoplayback requests to prevent YouTube CDN HTTP 403 rejections.
                if (isVideoPlaybackUrl && resolved.usePostMethod) {
                    builder
                        .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                        .setHttpBody(NewPipeStreamExtractor.YOUTUBE_POST_BODY)
                }

                builder.build()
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

    /**
     * Dedicated DataSource.Factory for synced Music Video playback (`jhmusic://ytvideo/{videoId}`).
     * Uses the exact same YouTube CDN playback headers & `POST {0x78, 0}` protocol without
     * occupying the 512MB audio SimpleCache.
     */
    fun createVideoDataSourceFactory(
        context: Context,
        okHttpClient: OkHttpClient,
        streamExtractor: NewPipeStreamExtractor,
    ): DataSource.Factory {
        val httpFactory = OkHttpDataSource.Factory(okHttpClient)
        val defaultFactory = DefaultDataSource.Factory(context, httpFactory)

        return ResolvingDataSource.Factory(defaultFactory) { dataSpec: DataSpec ->
            val uri = dataSpec.uri
            if (uri.scheme == "jhmusic" && uri.host == "ytvideo") {
                val videoId = uri.lastPathSegment
                    ?: throw IOException("Missing YouTube videoId in video URI: $uri")
                val resolved = try {
                    runBlocking { streamExtractor.extractBestVideoStream(videoId) }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (e: Throwable) {
                    streamExtractor.invalidateVideoCache(videoId)
                    throw IOException("Failed to extract video stream for $videoId: ${e.message}", e)
                }

                val rawUrl = resolved.videoUrl
                val isVideoPlaybackUrl = runCatching {
                    Uri.parse(rawUrl).path?.startsWith("/videoplayback") == true
                }.getOrDefault(false)

                val finalUrl = if (isVideoPlaybackUrl && !rawUrl.contains("&rn=")) {
                    "$rawUrl&rn=${requestNumberCounter.getAndIncrement()}"
                } else {
                    rawUrl
                }

                val headers = buildMap {
                    putAll(dataSpec.httpRequestHeaders)
                    putAll(resolved.extraHeaders)
                    put("User-Agent", resolved.userAgent ?: OkHttpNewPipeDownloader.USER_AGENT)
                    put("Accept", "*/*")
                    if (isVideoPlaybackUrl) {
                        put("TE", "trailers")
                    }
                }

                val builder = dataSpec.buildUpon()
                    .setUri(Uri.parse(finalUrl))
                    .setHttpRequestHeaders(headers)

                if (isVideoPlaybackUrl && resolved.usePostMethod) {
                    builder
                        .setHttpMethod(DataSpec.HTTP_METHOD_POST)
                        .setHttpBody(NewPipeStreamExtractor.YOUTUBE_POST_BODY)
                }

                builder.build()
            } else {
                dataSpec
            }
        }
    }
}
