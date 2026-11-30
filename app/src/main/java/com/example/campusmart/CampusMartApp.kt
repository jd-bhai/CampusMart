package com.example.campusmart

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session

/**
 * Tracks foreground/background transitions across the entire app so:
 * - Real-time Firebase `presence` (Active now / Last seen) updates automatically.
 * - Live notification listeners and background sync start whenever logged in.
 */
class CampusMartApp : Application(), Application.ActivityLifecycleCallbacks {

    private var startedActivities = 0
    private var isChangingConfig = false

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        FirebaseChatManager.initServerTimeOffset()
        registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        val wasInBackground = startedActivities == 0 && !isChangingConfig
        startedActivities++
        isChangingConfig = false

        if (wasInBackground) {
            onAppForegrounded()
        }
    }

    override fun onActivityStopped(activity: Activity) {
        isChangingConfig = activity.isChangingConfigurations
        startedActivities = (startedActivities - 1).coerceAtLeast(0)
        if (startedActivities == 0 && !isChangingConfig) {
            onAppBackgrounded()
        }
    }

    fun onAppForegrounded() {
        val session = Session(this)
        if (!session.isLoggedIn) return
        val me = Repo.getUser(this, session.userId) ?: return
        if (me.email.isNotBlank()) {
            FirebaseChatManager.setPresence(me.email, true)
            FirebaseChatManager.startGlobalListeners(this, me.email)
            startLiveSyncService()
            CloudPollJobService.schedulePeriodic(this)
        }
    }

    fun onAppBackgrounded() {
        val session = Session(this)
        if (!session.isLoggedIn) return
        val me = Repo.getUser(this, session.userId) ?: return
        if (me.email.isNotBlank()) {
            FirebaseChatManager.setPresence(me.email, false)
        }
    }

    fun startLiveSyncService() {
        val session = Session(this)
        if (!session.isLoggedIn) return
        runCatching {
            val intent = Intent(this, CampusMartSyncService::class.java)
            ContextCompat.startForegroundService(this, intent)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
    override fun onActivityResumed(activity: Activity) {}
    override fun onActivityPaused(activity: Activity) {}
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
    override fun onActivityDestroyed(activity: Activity) {}
}
