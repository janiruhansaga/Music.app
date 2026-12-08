package com.example.player

import android.app.Notification
import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadRequest
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.example.R
import com.example.domain.model.Track
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Media3 [DownloadService] powering true offline audio downloads into the shared [SimpleCache].
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class JHMusicDownloadService : DownloadService(
    FOREGROUND_NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    DOWNLOAD_CHANNEL_ID,
    R.string.download_channel_name,
    R.string.download_channel_desc,
) {

    @Inject
    lateinit var injectedDownloadManager: DownloadManager

    private lateinit var notificationHelper: DownloadNotificationHelper

    override fun onCreate() {
        super.onCreate()
        notificationHelper = DownloadNotificationHelper(this, DOWNLOAD_CHANNEL_ID)
    }

    override fun getDownloadManager(): DownloadManager = injectedDownloadManager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(
        downloads: MutableList<Download>,
        notMetRequirements: Int,
    ): Notification {
        return notificationHelper.buildProgressNotification(
            this,
            android.R.drawable.stat_sys_download,
            null,
            null,
            downloads,
            notMetRequirements,
        )
    }

    companion object {
        const val DOWNLOAD_CHANNEL_ID = "jhmusic_offline_downloads"
        private const val FOREGROUND_NOTIFICATION_ID = 4042

        fun enqueueTrackDownload(context: Context, track: Track) {
            if (track.isLocal) return
            val request = DownloadRequest.Builder(track.id, Uri.parse(track.playbackUri))
                .setCustomCacheKey(track.id)
                .setData(track.title.toByteArray())
                .build()
            sendAddDownload(
                context,
                JHMusicDownloadService::class.java,
                request,
                /* foreground = */ false,
            )
        }

        fun removeTrackDownload(context: Context, trackId: String) {
            sendRemoveDownload(
                context,
                JHMusicDownloadService::class.java,
                trackId,
                /* foreground = */ false,
            )
        }
    }
}
