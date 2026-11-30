package com.example.campusmart

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * OS-managed background JobService that runs even when CampusMart is completely closed
 * or after device reboot, polling Firebase RTDB REST & AwardSpace for new messages and
 * newly posted items and displaying heads-up popup notifications.
 */
class CloudPollJobService : JobService() {

    private val executor = Executors.newSingleThreadExecutor()

    override fun onStartJob(params: JobParameters?): Boolean {
        val session = Session(this)
        if (!session.isLoggedIn) {
            return false
        }
        val me = Repo.getUser(this, session.userId) ?: return false
        val myEmail = me.email.trim().lowercase()
        if (myEmail.isBlank()) return false

        executor.execute {
            try {
                pollFirebaseMessages(myEmail, session.lastNotifiedMsgTime)
                pollFirebaseFeedAlerts(myEmail, session.lastNotifiedItemTime)
                pollCloudPhpItems(myEmail)
            } catch (_: Exception) {
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true

    private fun pollFirebaseMessages(myEmail: String, watermark: Long) {
        val myKey = FirebaseChatManager.cleanEmailKey(myEmail)
        val jsonText = httpGet("${FirebaseChatManager.FIREBASE_DB_URL}/user_chats/$myKey.json") ?: return
        if (jsonText == "null" || !jsonText.startsWith("{")) return

        val obj = JSONObject(jsonText)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val entry = obj.optJSONObject(k) ?: continue
            val peerEmail = entry.optString("peerEmail", "").trim().lowercase()
            val peerName = entry.optString("peerName", "")
            val lastMsg = entry.optString("lastMessage", "")
            val lastTime = entry.optLong("lastTime", 0L)
            val lastSender = entry.optString("lastSenderEmail", "").trim().lowercase()

            if (peerEmail.isBlank() || peerEmail == myEmail) continue
            if (lastSender.isNotBlank() && lastSender == myEmail) continue
            if (watermark > 0L && lastTime <= watermark) continue

            val msgKey = "${lastTime}_${FirebaseChatManager.cleanEmailKey(peerEmail)}"
            NotificationHelper.notifyIncomingMessage(
                context = applicationContext,
                msgKey = msgKey,
                senderEmail = peerEmail,
                senderName = peerName,
                messageText = lastMsg,
                createdAt = lastTime
            )
            Repo.mergeRemoteChatMessage(
                context = applicationContext,
                senderEmail = peerEmail,
                senderName = peerName,
                receiverEmail = myEmail,
                receiverName = "",
                text = lastMsg,
                image = "",
                createdAt = lastTime
            )
        }
    }

    private fun pollFirebaseFeedAlerts(myEmail: String, itemWatermark: Long) {
        val jsonText = httpGet("${FirebaseChatManager.FIREBASE_DB_URL}/feed_alerts.json") ?: return
        if (jsonText == "null" || !jsonText.startsWith("{")) return

        val obj = JSONObject(jsonText)
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val entry = obj.optJSONObject(k) ?: continue
            val serverId = entry.optInt("serverId", 0)
            val title = entry.optString("title", "")
            val priceText = entry.optString("priceText", "")
            val mode = entry.optString("mode", "Sell")
            val sellerEmail = entry.optString("sellerEmail", "").trim().lowercase()
            val sellerName = entry.optString("sellerName", "")
            val createdAt = entry.optLong("createdAt", 0L)

            if (title.isBlank() || sellerEmail == myEmail) continue
            if (itemWatermark > 0L && createdAt <= itemWatermark) continue

            NotificationHelper.notifyNewListing(
                context = applicationContext,
                serverId = serverId,
                title = title,
                priceText = priceText,
                mode = mode,
                sellerEmail = sellerEmail,
                sellerName = sellerName,
                createdAt = createdAt
            )
        }
    }

    private fun pollCloudPhpItems(myEmail: String) {
        val jsonText = httpGet("${CampusMartRepository.BASE_URL}/get_items.php") ?: return
        if (!jsonText.startsWith("{")) return
        val root = JSONObject(jsonText)
        val arr = root.optJSONArray("items") ?: return
        val session = Session(applicationContext)
        val maxKnown = session.lastSeenMaxItemId
        if (maxKnown <= 0) return

        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optInt("id", 0)
            if (id <= maxKnown) continue
            val sellerId = o.optString("seller_id", "").trim().lowercase()
            if (sellerId == myEmail) continue

            val title = o.optString("title", "Campus Item")
            val price = o.optString("price", "0")
            val mode = o.optString("type", "Sell")
            val sellerName = o.optString("seller_name", "Student")
            val priceLabel = if (price == "0" || price.isBlank()) "Free" else "Rs $price"

            NotificationHelper.notifyNewListing(
                context = applicationContext,
                serverId = id,
                title = title,
                priceText = priceLabel,
                mode = mode,
                sellerEmail = sellerId,
                sellerName = sellerName,
                createdAt = System.currentTimeMillis()
            )
        }
    }

    private fun httpGet(urlStr: String): String? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000
            readTimeout = 8000
            requestMethod = "GET"
        }
        try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText().trim() }
            } else null
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    companion object {
        private const val PERIODIC_JOB_ID = 4101
        private const val FOLLOWUP_JOB_ID = 4102

        fun schedulePeriodic(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val existing = scheduler.allPendingJobs.any { it.id == PERIODIC_JOB_ID }
            if (existing) return

            val component = ComponentName(context, CloudPollJobService::class.java)
            val info = JobInfo.Builder(PERIODIC_JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(15 * 60 * 1000L)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun scheduleQuickFollowUp(context: Context) {
            val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val component = ComponentName(context, CloudPollJobService::class.java)
            val info = JobInfo.Builder(FOLLOWUP_JOB_ID, component)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(15_000L)
                .setOverrideDeadline(45_000L)
                .build()
            runCatching { scheduler.schedule(info) }
        }
    }
}
