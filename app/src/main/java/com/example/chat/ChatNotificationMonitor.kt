package com.example.chat

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.Person
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.security.SecureStorageFactory
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real-time WhatsApp-style chat notification monitor for JH Music.
 * Listens to all joined chat rooms & communities whenever a user is signed in (both in foreground
 * on other tabs and while JH Music is in the background / playing music) and posts rich
 * NotificationCompat.MessagingStyle alerts respecting per-UID privacy preview settings and
 * lock-screen redaction (`VISIBILITY_PRIVATE` + redacted `publicVersion`).
 */
@Singleton
class ChatNotificationMonitor @Inject constructor(
    @ApplicationContext private val appContext: Context,
) {
    companion object {
        const val CHANNEL_ID = "jhmusic_chat_messages"
        const val EXTRA_OPEN_CHAT_ROOM_ID = "extra_open_chat_room_id"
        private const val PREFS_NAME = "jh_chat_notif_seen_state"
    }

    private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
    private val prefs by lazy {
        SecureStorageFactory.createEncryptedPrefs(appContext, PREFS_NAME)
    }
    private val postedNotificationIds = ConcurrentHashMap.newKeySet<Int>()

    private var roomsListener: ListenerRegistration? = null
    private var attachedUid: String? = null
    private var authListenerRegistered = false
    private var initialSnapshotProcessed = false

    @Volatile
    private var isAppInForeground: Boolean = true

    @Volatile
    private var activeOpenRoomId: String? = null

    private val _pendingOpenRoomId = MutableStateFlow<String?>(null)
    val pendingOpenRoomId: StateFlow<String?> = _pendingOpenRoomId.asStateFlow()

    private val authStateListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val uid = firebaseAuth.currentUser?.uid
        if (uid != attachedUid) {
            attachForUser(uid)
        }
    }

    fun ensureStarted() {
        createNotificationChannel()
        if (!authListenerRegistered) {
            authListenerRegistered = true
            Firebase.auth.addAuthStateListener(authStateListener)
        }
        val uid = Firebase.auth.currentUser?.uid
        if (uid != attachedUid) {
            attachForUser(uid)
        }
    }

    fun setAppForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
    }

    fun setActiveOpenRoom(roomId: String?) {
        activeOpenRoomId = roomId
        if (!roomId.isNullOrBlank()) {
            NotificationManagerCompat.from(appContext).cancel(notificationIdForRoom(roomId))
        }
    }

    fun requestOpenRoomFromNotification(roomId: String?) {
        if (!roomId.isNullOrBlank()) {
            _pendingOpenRoomId.value = roomId
        }
    }

    fun consumePendingOpenRoom() {
        _pendingOpenRoomId.value = null
    }

    @Synchronized
    fun clearAllForSignOut() {
        roomsListener?.remove()
        roomsListener = null
        attachedUid = null
        initialSnapshotProcessed = false
        activeOpenRoomId = null
        _pendingOpenRoomId.value = null
        val manager = NotificationManagerCompat.from(appContext)
        postedNotificationIds.forEach { id ->
            runCatching { manager.cancel(id) }
        }
        postedNotificationIds.clear()
        runCatching { prefs.edit().clear().apply() }
    }

    @Synchronized
    private fun attachForUser(uid: String?) {
        roomsListener?.remove()
        roomsListener = null
        attachedUid = uid
        initialSnapshotProcessed = false

        if (uid.isNullOrBlank()) return

        val databaseId = runCatching {
            appContext.getString(R.string.firestore_database_id)
        }.getOrDefault("(default)")

        val db = runCatching { FirebaseFirestore.getInstance(databaseId) }.getOrNull() ?: return

        roomsListener = db.collection("chat_rooms")
            .whereArrayContains("memberUids", uid)
            .addSnapshotListener { snapshot, error ->
                if (error != null || snapshot == null) return@addSnapshotListener
                val rooms = snapshot.documents.mapNotNull { doc ->
                    runCatching {
                        doc.toObject(
                            ChatRoom::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    }.getOrNull()
                }

                scope.launch {
                    runCatching {
                        if (!initialSnapshotProcessed) {
                            // Baseline existing timestamps on first snapshot so old chats never spam alerts
                            initialSnapshotProcessed = true
                            val editor = prefs.edit()
                            rooms.forEach { room ->
                                val ts = room.updatedAt?.toDate()?.time ?: 0L
                                val stored = prefs.getLong(roomKey(uid, room.id), 0L)
                                if (ts > stored) {
                                    editor.putLong(roomKey(uid, room.id), ts)
                                }
                            }
                            editor.apply()
                            return@launch
                        }

                        rooms.forEach { room ->
                            val updatedMs = room.updatedAt?.toDate()?.time ?: return@forEach
                            val key = roomKey(uid, room.id)
                            val lastSeenMs = prefs.getLong(key, 0L)
                            if (updatedMs <= lastSeenMs) return@forEach

                            // Persist new watermark immediately
                            prefs.edit().putLong(key, updatedMs).apply()

                            // Skip own messages, system messages, or messages in the currently open room while app is foreground
                            if (room.lastSenderId.isBlank() || room.lastSenderId == uid) return@forEach
                            if (room.lastMessageType == "system") return@forEach
                            if (isAppInForeground && activeOpenRoomId == room.id) return@forEach

                            val hidePreview = runCatching {
                                ChatLockManager(appContext, uid).shouldHideNotificationPreview()
                            }.getOrDefault(true)
                            postWhatsAppStyleNotification(
                                room = room,
                                currentUserId = uid,
                                timestampMs = updatedMs,
                                hidePreview = hidePreview,
                            )
                        }
                    }
                }
            }
    }

    private fun postWhatsAppStyleNotification(
        room: ChatRoom,
        currentUserId: String,
        timestampMs: Long,
        hidePreview: Boolean,
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        createNotificationChannel()

        val roomTitle = room.displayTitle(currentUserId)
        val senderDisplay = room.memberNames[room.lastSenderId]?.takeIf { it.isNotBlank() } ?: roomTitle
        val senderTag = room.memberTags[room.lastSenderId]?.takeIf { it.isNotBlank() }
        val formattedSender = if (senderTag != null) "$senderDisplay [$senderTag]" else senderDisplay

        val messageBody = if (hidePreview) {
            "New encrypted message (preview hidden)"
        } else {
            room.lastMessageText.ifBlank { "Sent a new message" }
        }

        val openIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_CHAT_ROOM_ID, room.id)
        }
        val pendingIntent = PendingIntent.getActivity(
            appContext,
            notificationIdForRoom(room.id),
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val mePerson = Person.Builder()
            .setName("You")
            .setKey(currentUserId)
            .build()

        val senderPerson = Person.Builder()
            .setName(if (hidePreview) "JH Music Chat" else formattedSender)
            .setKey(room.lastSenderId)
            .build()

        val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
        if (room.groupChat || room.community) {
            messagingStyle.setGroupConversation(true)
            messagingStyle.setConversationTitle(if (hidePreview) "JH Music Chat" else roomTitle)
        }
        messagingStyle.addMessage(messageBody, timestampMs, senderPerson)

        val publicRedactedNotification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("JH Music Chat")
            .setContentText("New private message")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .build()

        val notifId = notificationIdForRoom(room.id)
        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setStyle(messagingStyle)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicRedactedNotification)
            .build()

        runCatching {
            postedNotificationIds.add(notifId)
            NotificationManagerCompat.from(appContext).notify(notifId, notification)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "JH Music Chat & Communities",
                    NotificationManager.IMPORTANCE_HIGH,
                ).apply {
                    description = "WhatsApp-style alerts for incoming messages, replies, and mentions"
                    enableVibration(true)
                    setShowBadge(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private fun roomKey(uid: String, roomId: String): String = "seen_${uid}_$roomId"

    private fun notificationIdForRoom(roomId: String): Int = 44_000 + (roomId.hashCode() and 0x0FFF)
}
