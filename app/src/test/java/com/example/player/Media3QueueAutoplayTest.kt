package com.example.player

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.Track
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Media3QueueAutoplayTest {

    private fun Track.toTestMediaItem(): MediaItem {
        val extras = Bundle().apply {
            putString("jhmusic_album", album)
            putLong("jhmusic_duration_ms", durationMs)
            putBoolean("jhmusic_is_local", isLocal)
            putString("jhmusic_local_uri", localUri)
            putString("jhmusic_thumbnail", thumbnailUrl)
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album.ifBlank { null })
            .setExtras(extras)
            .build()
        val requestMetadata = MediaItem.RequestMetadata.Builder()
            .setMediaUri(Uri.parse(playbackUri))
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(playbackUri)
            .setCustomCacheKey(if (isLocal) null else id)
            .setRequestMetadata(requestMetadata)
            .setMediaMetadata(metadata)
            .build()
    }

    @Test
    fun `songDeduplicator strips all bracket variants safely without crashing`() {
        val seed = Track(id = "xjvlSGK0EZg", title = "Dear Rastha", artist = "Hasalaka Sheela")
        val dupCurly = Track(id = "dup11111111", title = "Dear Rastha {Official Audio}", artist = "Hasalaka Sheela")
        val dupSquare = Track(id = "dup22222222", title = "Dear Rastha [Lyrics Video]", artist = "Fan Channel")
        val distinct = Track(id = "FxDK5dx127A", title = "Done Deal (Official Music Video)", artist = "Hasalaka Sheela")

        assertTrue(SongDeduplicator.isSameSong(seed, dupCurly))
        assertTrue(SongDeduplicator.isSameSong(seed, dupSquare))
        assertFalse(SongDeduplicator.isSameSong(seed, distinct))

        val filtered = SongDeduplicator.filterUniqueCandidates(
            candidates = listOf(dupCurly, dupSquare, distinct),
            existing = listOf(seed),
        )
        assertEquals(listOf("FxDK5dx127A"), filtered.map { it.id })
    }

    @Test
    fun `mediaController addMediaItems appends tracks to MediaSession ExoPlayer`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val player = ExoPlayer.Builder(context).build()

        val callback = object : MediaSession.Callback {
            override fun onAddMediaItems(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo,
                mediaItems: MutableList<MediaItem>,
            ): ListenableFuture<MutableList<MediaItem>> {
                val resolved = mediaItems.map { item ->
                    if (item.localConfiguration != null) {
                        item
                    } else {
                        val extras = item.mediaMetadata.extras
                        val isLocal = extras?.getBoolean("jhmusic_is_local", false) ?: false
                        val localUri = extras?.getString("jhmusic_local_uri")
                        val uri = item.requestMetadata.mediaUri
                            ?: when {
                                isLocal && !localUri.isNullOrBlank() -> Uri.parse(localUri)
                                item.mediaId.isNotBlank() -> Uri.parse("${Track.YT_SCHEME_PREFIX}${item.mediaId}")
                                else -> null
                            }
                        if (uri != null) {
                            item.buildUpon()
                                .setUri(uri)
                                .setCustomCacheKey(if (isLocal) null else item.mediaId.ifBlank { null })
                                .build()
                        } else {
                            item
                        }
                    }
                }.toMutableList()
                return Futures.immediateFuture(resolved)
            }
        }

        val session = MediaSession.Builder(context, player)
            .setId("test_autoplay_session")
            .setCallback(callback)
            .build()

        val controllerFuture = MediaController.Builder(context, session.token).buildAsync()
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        val controller = controllerFuture.get(5, TimeUnit.SECONDS)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val seed = Track(id = "xjvlSGK0EZg", title = "Dear Rastha", artist = "Hasalaka Sheela")
        val upNext = listOf(
            Track(id = "FxDK5dx127A", title = "Done Deal", artist = "Hasalaka Sheela"),
            Track(id = "cXQEgIzeGRk", title = "Jadi Mudi", artist = "SHAN PUTHA & Maduwa"),
            Track(id = "XYgSJn_8Mno", title = "Colombo Rebellion", artist = "Kevin Smokio"),
        )

        controller.setMediaItems(listOf(seed.toTestMediaItem()), 0, 0L)
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, controller.mediaItemCount)
        assertEquals(1, player.mediaItemCount)

        val beforeCount = controller.mediaItemCount
        controller.addMediaItems(upNext.map { it.toTestMediaItem() })
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        assertTrue("Expected controller count > $beforeCount, got ${controller.mediaItemCount}", controller.mediaItemCount > beforeCount)
        assertEquals(4, controller.mediaItemCount)
        assertEquals(4, player.mediaItemCount)
        assertEquals("FxDK5dx127A", controller.getMediaItemAt(1).mediaId)
        assertEquals("Done Deal", controller.getMediaItemAt(1).mediaMetadata.title?.toString())

        controller.release()
        session.release()
        player.release()
    }
}
