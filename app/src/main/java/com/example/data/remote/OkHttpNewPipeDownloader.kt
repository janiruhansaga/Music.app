package com.example.data.remote

import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.io.IOException

/**
 * OkHttp-backed [Downloader] required by NewPipe Extractor to execute YouTube requests on-device.
 * Injects YouTube's consent bypass cookie (`SOCS=CAI`) and consistent Accept-Language headers
 * when absent so watch-page & InnerTube requests do not hit consent walls.
 */
class OkHttpNewPipeDownloader(
    private val client: OkHttpClient,
) : Downloader() {

    @Throws(IOException::class, ReCaptchaException::class)
    override fun execute(request: Request): Response {
        val httpMethod = request.httpMethod()
        val url = request.url()
        val headers = request.headers()
        val dataToSend = request.dataToSend()

        val requestBody = when {
            dataToSend != null -> dataToSend.toRequestBody(null)
            httpMethod.equals("POST", ignoreCase = true) ||
                httpMethod.equals("PUT", ignoreCase = true) -> ByteArray(0).toRequestBody(null)
            else -> null
        }

        val okHttpRequestBuilder = okhttp3.Request.Builder()
            .method(httpMethod, requestBody)
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept-Language", "en-US,en;q=0.9")

        var hasCookie = false
        headers.forEach { (headerName, headerValues) ->
            if (headerName.equals("Cookie", ignoreCase = true)) {
                hasCookie = true
            }
            okHttpRequestBuilder.removeHeader(headerName)
            headerValues.forEach { value ->
                okHttpRequestBuilder.addHeader(headerName, value)
            }
        }

        if (!hasCookie && isYouTubeWebUrl(url)) {
            okHttpRequestBuilder.header("Cookie", YOUTUBE_CONSENT_COOKIE)
        }

        client.newCall(okHttpRequestBuilder.build()).execute().use { response ->
            if (response.code == 429) {
                throw ReCaptchaException("reCaptcha challenge requested by YouTube", url)
            }
            val bodyString = response.body?.string().orEmpty()
            val latestUrl = response.request.url.toString()
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                bodyString,
                latestUrl,
            )
        }
    }

    private fun isYouTubeWebUrl(url: String): Boolean {
        return (url.contains("youtube.com", ignoreCase = true) ||
            url.contains("youtu.be", ignoreCase = true)) &&
            !url.contains("youtubei.googleapis.com", ignoreCase = true)
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"
        private const val YOUTUBE_CONSENT_COOKIE = "SOCS=CAI"
    }
}
