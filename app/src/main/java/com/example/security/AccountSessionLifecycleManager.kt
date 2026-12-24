package com.example.security

import android.content.Context
import com.example.chat.ChatMediaHelper
import com.example.chat.ChatNotificationMonitor
import com.example.chat.ChatViewModel
import com.example.chat.archive.ChatArchiveDatabase

/**
 * Coordinates complete, account-isolated session teardown on sign-out and background lock.
 *
 * Security invariants:
 * - Preserves all cloud backups untouched (never deletes `/users/{uid}/backups/...`).
 * - Immediately locks the Chat Vault, wipes in-memory backup passphrases, closes per-UID
 *   chat archive DB handles, cancels all active chat notifications, and sweeps temporary
 *   voice note cache files so another user signing into the same device cannot view prior
 *   session data.
 */
object AccountSessionLifecycleManager {

    fun performSignOutTeardown(
        appContext: Context,
        chatViewModel: ChatViewModel?,
        chatNotificationMonitor: ChatNotificationMonitor?,
    ) {
        // 1. Lock chat vault, stop voice playback/recording, wipe in-memory backup passphrase
        chatViewModel?.onSignOutTeardown()

        // 2. Cancel all active chat notifications and stop room tracking for signed-out account
        chatNotificationMonitor?.clearAllForSignOut()

        // 3. Close per-UID local chat archive DB handles (cloud backups remain intact)
        ChatArchiveDatabase.closeAllForAccountSwitch()

        // 4. Sweep any temporary voice note files from cacheDir
        ChatMediaHelper.sweepOrphanedVoiceCache(appContext)
    }
}
