package com.example.campusmart

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session

/**
 * Lightweight background listener service that keeps Firebase Realtime Database
 * listeners alive when the user presses Home or switches to other apps,
 * delivering popup notifications immediately for new messages & new item posts.
 */
class CampusMartSyncService : Service() {

    override fun onCreate() {
        super.onCreate()
        val notif = NotificationHelper.buildOngoingSyncNotification(this)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING
        } else {
            0
        }
        runCatching {
            ServiceCompat.startForeground(
                this,
                NotificationHelper.ONGOING_SYNC_NOTIF_ID,
                notif,
                type
            )
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = Session(this)
        if (!session.isLoggedIn) {
            stopSelf()
            return START_NOT_STICKY
        }
        val me = Repo.getUser(this, session.userId)
        if (me == null || me.email.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        FirebaseChatManager.startGlobalListeners(this, me.email)
        CloudPollJobService.schedulePeriodic(this)
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val session = Session(this)
        if (session.isLoggedIn) {
            Repo.getUser(this, session.userId)?.let { me ->
                if (me.email.isNotBlank()) {
                    FirebaseChatManager.setPresence(me.email, false)
                }
            }
            // Ensure background polling runs even after the user swipes the app closed
            CloudPollJobService.schedulePeriodic(this)
            CloudPollJobService.scheduleQuickFollowUp(this)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
