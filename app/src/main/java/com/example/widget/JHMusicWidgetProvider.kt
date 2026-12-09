package com.example.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.example.MainActivity
import com.example.player.PlaybackController
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Home Screen Music Widget provider handling Play/Pause, Previous, and Next controls
 * directly from the Android launcher without opening JH Music.
 */
@AndroidEntryPoint
class JHMusicWidgetProvider : AppWidgetProvider() {

    @Inject
    lateinit var playbackController: PlaybackController

    @Inject
    lateinit var widgetUpdater: JHMusicWidgetUpdater

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        widgetUpdater.refreshAllWidgets()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_PLAY_PAUSE -> {
                if (playbackController.state.value.currentTrack == null) {
                    launchApp(context)
                } else {
                    playbackController.togglePlayPause()
                }
            }
            ACTION_NEXT -> {
                if (playbackController.state.value.currentTrack == null) {
                    launchApp(context)
                } else {
                    playbackController.skipNext()
                }
            }
            ACTION_PREV -> {
                if (playbackController.state.value.currentTrack == null) {
                    launchApp(context)
                } else {
                    playbackController.skipPrevious()
                }
            }
        }
    }

    private fun launchApp(context: Context) {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { context.startActivity(launchIntent) }
    }

    companion object {
        const val ACTION_PLAY_PAUSE = "com.example.widget.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "com.example.widget.ACTION_NEXT"
        const val ACTION_PREV = "com.example.widget.ACTION_PREV"
    }
}
