package com.example.commute

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.MainActivity
import com.example.R
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

/**
 * Play-policy-compliant foreground location service (`foregroundServiceType="location"`)
 * that keeps GPS tracking alive while the commuter's screen is off on the bus or train,
 * displaying live distance remaining and a quick Stop Alarm action.
 */
@AndroidEntryPoint
class CommuteAlarmService : Service() {

    @Inject
    lateinit var commuteAlarmManager: CommuteAlarmManager

    private val notificationManager by lazy {
        getSystemService(NOTIFICATION_SERVICE) as NotificationManager
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_ALARM -> {
                commuteAlarmManager.stopAlarm()
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_SHOW_ARRIVED -> {
                val stopName = intent.getStringExtra(EXTRA_STOP_NAME).orEmpty().ifBlank { "Your Stop" }
                val radius = intent.getIntExtra(EXTRA_RADIUS_METERS, 100)
                val notification = buildArrivedNotification(stopName, radius)
                promoteToForeground(notification)
                return START_NOT_STICKY
            }

            ACTION_UPDATE_TRACKING -> {
                val stopName = intent.getStringExtra(EXTRA_STOP_NAME).orEmpty().ifBlank { "Your Stop" }
                val distanceText = intent.getStringExtra(EXTRA_DISTANCE_TEXT).orEmpty().ifBlank { "Locating…" }
                val radius = intent.getIntExtra(EXTRA_RADIUS_METERS, 100)
                val notification = buildTrackingNotification(stopName, distanceText, radius)
                notificationManager.notify(NOTIFICATION_ID, notification)
                return START_STICKY
            }

            else -> {
                val stopName = intent?.getStringExtra(EXTRA_STOP_NAME).orEmpty().ifBlank { "Your Stop" }
                val radius = intent?.getIntExtra(EXTRA_RADIUS_METERS, 100) ?: 100
                val notification = buildTrackingNotification(stopName, "Acquiring GPS…", radius)
                promoteToForeground(notification)
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground(notification: Notification) {
        val serviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, serviceType)
    }

    private fun ensureNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val trackingChannel = NotificationChannel(
                CHANNEL_TRACKING,
                getString(R.string.commute_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.commute_channel_desc)
                setShowBadge(false)
            }
            val arrivalChannel = NotificationChannel(
                CHANNEL_ARRIVAL,
                "Stop Arrival Alert",
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = "High-priority alert when approaching your bus or train stop"
                enableVibration(true)
            }
            notificationManager.createNotificationChannel(trackingChannel)
            notificationManager.createNotificationChannel(arrivalChannel)
        }
    }

    private fun buildTrackingNotification(
        stopName: String,
        distanceText: String,
        radiusMeters: Int,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopActionIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, CommuteAlarmService::class.java).apply { action = ACTION_STOP_ALARM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_TRACKING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Stop Alarm: $stopName")
            .setContentText("$distanceText away • Music pauses at ${radiusMeters}m")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Stop Alarm", stopActionIntent)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()
    }

    private fun buildArrivedNotification(
        stopName: String,
        radiusMeters: Int,
    ): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            12,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val dismissIntent = PendingIntent.getService(
            this,
            13,
            Intent(this, CommuteAlarmService::class.java).apply { action = ACTION_STOP_ALARM },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        return NotificationCompat.Builder(this, CHANNEL_ARRIVAL)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("Approaching $stopName!")
            .setContentText("Within ${radiusMeters}m — music paused. Get ready to get off.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Dismiss", dismissIntent)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 4207
        private const val CHANNEL_TRACKING = "jh_commute_tracking"
        private const val CHANNEL_ARRIVAL = "jh_commute_arrival"

        const val ACTION_START_TRACKING = "com.example.commute.ACTION_START_TRACKING"
        const val ACTION_UPDATE_TRACKING = "com.example.commute.ACTION_UPDATE_TRACKING"
        const val ACTION_SHOW_ARRIVED = "com.example.commute.ACTION_SHOW_ARRIVED"
        const val ACTION_STOP_ALARM = "com.example.commute.ACTION_STOP_ALARM"

        const val EXTRA_STOP_NAME = "extra_stop_name"
        const val EXTRA_DISTANCE_TEXT = "extra_distance_text"
        const val EXTRA_RADIUS_METERS = "extra_radius_meters"
    }
}
