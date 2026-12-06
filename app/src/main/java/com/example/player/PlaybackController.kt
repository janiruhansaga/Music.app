package com.example.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.data.local.HistoryDao
import com.example.data.local.PlayHistoryEntity
import com.example.data.local.SongDao
import com.example.data.local.SongEntity
import com.example.domain.model.Track
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

@Immutable
data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val errorMessage: String? = null,
)

/**
 * Application-scoped controller wrapping Media3 [MediaController] connected to
 * [HidaraPlaybackService]. Exposes reactive playback & queue state and persists play history.
 */
@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val songDao: SongDao,
    private val historyDao: HistoryDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    private var mediaController: MediaController? = null
    private var lastRecordedHistoryId: String? = null

    init {
        connectToService()
        startProgressTicker()
    }

    private fun connectToService() {
        scope.launch {
            runCatching {
                val token = SessionToken(
                    context,
                    ComponentName(context, HidaraPlaybackService::class.java),
                )
                val controller = MediaController.Builder(context, token).buildAsync().await()
                mediaController = controller
                controller.addListener(playerListener)
                syncStateFromController(controller)
            }
        }
    }

    private fun startProgressTicker() {
        scope.launch {
            while (isActive) {
                val controller = mediaController
                if (controller != null && (controller.isPlaying || controller.playbackState == Player.STATE_BUFFERING)) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0L }
                        ?: _state.value.currentTrack?.durationMs
                        ?: 0L
                    _state.update {
                        it.copy(
                            positionMs = pos,
                            durationMs = dur,
                            isPlaying = controller.isPlaying,
                            isBuffering = controller.playbackState == Player.STATE_BUFFERING,
                        )
                    }
                }
                delay(250L)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncStateFromController(player)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            mediaItem?.toTrackOrNull()?.let { track ->
                recordPlayHistory(track)
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    errorMessage = error.cause?.message ?: error.message ?: "Playback failed",
                )
            }
        }
    }

    private fun syncStateFromController(player: Player) {
        val queue = buildList {
            for (i in 0 until player.mediaItemCount) {
                player.getMediaItemAt(i).toTrackOrNull()?.let { add(it) }
            }
        }
        val currentIndex = player.currentMediaItemIndex.takeIf { it in queue.indices } ?: -1
        val currentTrack = queue.getOrNull(currentIndex)
        val duration = player.duration.takeIf { it > 0L } ?: currentTrack?.durationMs ?: 0L

        _state.update { prev ->
            prev.copy(
                currentTrack = currentTrack,
                queue = queue,
                currentIndex = currentIndex,
                isPlaying = player.isPlaying,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                positionMs = player.currentPosition.coerceAtLeast(0L),
                durationMs = duration,
                shuffleEnabled = player.shuffleModeEnabled,
                repeatMode = player.repeatMode,
                errorMessage = if (player.playbackState == Player.STATE_READY) null else prev.errorMessage,
            )
        }
    }

    fun playTrack(track: Track, contextQueue: List<Track> = listOf(track)) {
        val normalizedQueue = if (contextQueue.any { it.id == track.id }) {
            contextQueue
        } else {
            listOf(track) + contextQueue
        }
        val startIndex = normalizedQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        playQueue(normalizedQueue, startIndex)
    }

    fun playQueue(tracks: List<Track>, startIndex: Int = 0) {
        if (tracks.isEmpty()) return
        scope.launch {
            val controller = ensureConnected() ?: return@launch
            val items = tracks.map { it.toMediaItem() }
            val safeIndex = startIndex.coerceIn(0, items.lastIndex)
            _state.update { it.copy(errorMessage = null, isBuffering = true) }
            controller.setMediaItems(items, safeIndex, 0L)
            controller.prepare()
            controller.play()
            recordPlayHistory(tracks[safeIndex])
        }
    }

    fun addToQueue(track: Track) {
        scope.launch {
            val controller = ensureConnected() ?: return@launch
            if (controller.mediaItemCount == 0) {
                playTrack(track)
            } else {
                controller.addMediaItem(track.toMediaItem())
                syncStateFromController(controller)
            }
        }
    }

    fun playQueueIndex(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            controller.seekToDefaultPosition(index)
            controller.play()
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        val controller = mediaController ?: return
        val count = controller.mediaItemCount
        if (fromIndex in 0 until count && toIndex in 0 until count && fromIndex != toIndex) {
            controller.moveMediaItem(fromIndex, toIndex)
            syncStateFromController(controller)
        }
    }

    fun removeQueueItem(index: Int) {
        val controller = mediaController ?: return
        if (index in 0 until controller.mediaItemCount) {
            controller.removeMediaItem(index)
            syncStateFromController(controller)
        }
    }

    fun togglePlayPause() {
        val controller = mediaController ?: return
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.playbackState == Player.STATE_IDLE || controller.playbackState == Player.STATE_ENDED) {
                controller.prepare()
            }
            controller.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val controller = mediaController ?: return
        val clamped = positionMs.coerceAtLeast(0L)
        controller.seekTo(clamped)
        _state.update { it.copy(positionMs = clamped) }
    }

    fun skipNext() {
        val controller = mediaController ?: return
        if (controller.hasNextMediaItem()) {
            controller.seekToNextMediaItem()
            controller.play()
        }
    }

    fun skipPrevious() {
        val controller = mediaController ?: return
        if (controller.currentPosition > 3_500L) {
            controller.seekTo(0L)
        } else if (controller.hasPreviousMediaItem()) {
            controller.seekToPreviousMediaItem()
            controller.play()
        } else {
            controller.seekTo(0L)
        }
    }

    fun toggleShuffle() {
        val controller = mediaController ?: return
        controller.shuffleModeEnabled = !controller.shuffleModeEnabled
        syncStateFromController(controller)
    }

    fun cycleRepeatMode() {
        val controller = mediaController ?: return
        controller.repeatMode = when (controller.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
        syncStateFromController(controller)
    }

    fun dismissError() {
        _state.update { it.copy(errorMessage = null) }
    }

    private suspend fun ensureConnected(): MediaController? {
        mediaController?.let { return it }
        return runCatching {
            val token = SessionToken(
                context,
                ComponentName(context, HidaraPlaybackService::class.java),
            )
            val controller = MediaController.Builder(context, token).buildAsync().await()
            mediaController = controller
            controller.addListener(playerListener)
            controller
        }.getOrNull()
    }

    private fun recordPlayHistory(track: Track) {
        if (lastRecordedHistoryId == track.id) return
        lastRecordedHistoryId = track.id
        scope.launch(Dispatchers.IO) {
            runCatching {
                val existing = songDao.getSongById(track.id)
                if (existing == null) {
                    songDao.insertIgnore(SongEntity.fromDomain(track))
                }
                historyDao.deleteEntriesForSong(track.id)
                historyDao.insertHistory(PlayHistoryEntity(songId = track.id))
            }
        }
    }

    @OptIn(UnstableApi::class)
    private fun Track.toMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString(EXTRA_ALBUM, album)
            putLong(EXTRA_DURATION_MS, durationMs)
            putBoolean(EXTRA_IS_LOCAL, isLocal)
            putString(EXTRA_LOCAL_URI, localUri)
            putString(EXTRA_THUMBNAIL, thumbnailUrl)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album.ifBlank { null })
            .setArtworkUri(thumbnailUrl?.let { Uri.parse(it) })
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playbackUri)
            .setCustomCacheKey(if (isLocal) null else id)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun MediaItem.toTrackOrNull(): Track? {
        val id = mediaId.ifBlank { return null }
        val meta = mediaMetadata
        val extras = meta.extras
        return Track(
            id = id,
            title = meta.title?.toString().orEmpty().ifBlank { "Unknown Track" },
            artist = meta.artist?.toString().orEmpty().ifBlank { "Unknown Artist" },
            album = extras?.getString(EXTRA_ALBUM) ?: meta.albumTitle?.toString().orEmpty(),
            durationMs = extras?.getLong(EXTRA_DURATION_MS, 0L) ?: 0L,
            thumbnailUrl = extras?.getString(EXTRA_THUMBNAIL) ?: meta.artworkUri?.toString(),
            isLocal = extras?.getBoolean(EXTRA_IS_LOCAL, false) ?: false,
            localUri = extras?.getString(EXTRA_LOCAL_URI),
        )
    }

    companion object {
        private const val EXTRA_ALBUM = "hidara_album"
        private const val EXTRA_DURATION_MS = "hidara_duration_ms"
        private const val EXTRA_IS_LOCAL = "hidara_is_local"
        private const val EXTRA_LOCAL_URI = "hidara_local_uri"
        private const val EXTRA_THUMBNAIL = "hidara_thumbnail"
    }
}
