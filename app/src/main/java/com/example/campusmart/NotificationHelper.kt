package com.example.campusmart

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.TaskStackBuilder
import androidx.core.content.ContextCompat
import com.example.campusmart.data.AppNotification
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session

/**
 * Handles Android notification channels, heads-up popup notifications, and saving
 * alerts into the local Notifications history page.
 */
object NotificationHelper {

    const val CHANNEL_MESSAGES = "campusmart_messages"
    const val CHANNEL_LISTINGS = "campusmart_listings"
    const val CHANNEL_SYNC = "campusmart_sync"
    const val ONGOING_SYNC_NOTIF_ID = 1001

    /** Tracks the chat peer currently open on screen to suppress redundant popups. */
    @Volatile
    var activeChatPeerEmail: String? = null

    /** Callback triggered on the main thread when a new notification is saved. */
    @Volatile
    var onNotificationCountChanged: (() -> Unit)? = null

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val msgChannel = NotificationChannel(
            CHANNEL_MESSAGES,
            "Chat Messages",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Popup alerts when another student sends you a message"
            enableVibration(true)
            enableLights(true)
        }

        val itemChannel = NotificationChannel(
            CHANNEL_LISTINGS,
            "New Campus Listings",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Popup alerts when someone posts an item for Sell or Lend"
            enableVibration(true)
            enableLights(true)
        }

        val syncChannel = NotificationChannel(
            CHANNEL_SYNC,
            "Live Connection",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Keeps live chat & alerts connected in background"
            setShowBadge(false)
        }

        nm.createNotificationChannel(msgChannel)
        nm.createNotificationChannel(itemChannel)
        nm.createNotificationChannel(syncChannel)
    }

    fun buildOngoingSyncNotification(context: Context): Notification {
        ensureChannels(context)
        val openHomeIntent = Intent(context, Home::class.java)
        val pi = PendingIntent.getActivity(
            context,
            0,
            openHomeIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(context, CHANNEL_SYNC)
            .setSmallIcon(R.drawable.ic_notifications)
            .setContentTitle("CampusMart Live")
            .setContentText("Connected for instant messages & item alerts")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(pi)
            .build()
    }

    fun hasPostPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun notifyIncomingMessage(
        context: Context,
        msgKey: String,
        senderEmail: String,
        senderName: String,
        messageText: String,
        createdAt: Long
    ) {
        val session = Session(context)
        if (!session.isLoggedIn) return
        val me = Repo.getUser(context, session.userId) ?: return
        val cleanSender = senderEmail.trim().lowercase()
        if (cleanSender.isBlank() || cleanSender == me.email.trim().lowercase()) return

        val dedupKey = "msg_$msgKey"
        if (session.hasNotifiedKey(dedupKey)) return
        session.markNotifiedKey(dedupKey)
        if (createdAt > session.lastNotifiedMsgTime) {
            session.lastNotifiedMsgTime = createdAt
        }

        val displaySender = senderName.ifBlank { cleanSender.substringBefore('@') }
        val preview = messageText.ifBlank { "Sent a photo" }
        val isCurrentlyViewingThisChat =
            activeChatPeerEmail?.trim()?.equals(cleanSender, ignoreCase = true) == true

        // Save in Notifications page history
        val inserted = Repo.addNotificationIfNew(
            context = context,
            notifKey = dedupKey,
            type = AppNotification.TYPE_MESSAGE,
            title = "Message from $displaySender",
            body = preview,
            refId = "",
            peerEmail = cleanSender,
            isRead = isCurrentlyViewingThisChat,
            createdAt = createdAt
        )
        if (!inserted) return

        onNotificationCountChanged?.invoke()

        // Don't show heads-up popup if the user is already inside this chat screen
        if (isCurrentlyViewingThisChat) return
        if (!hasPostPermission(context)) return

        ensureChannels(context)
        val detailIntent = Intent(context, ChatDetail::class.java).apply {
            putExtra(ChatDetail.EXTRA_PEER_EMAIL, cleanSender)
            putExtra(ChatDetail.EXTRA_PEER_NAME, displaySender)
        }
        val pendingIntent = TaskStackBuilder.create(context).run {
            addNextIntentWithParentStack(detailIntent)
            getPendingIntent(
                cleanSender.hashCode(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_notifications)
            .setColor(0xFF12306B.toInt())
            .setContentTitle(displaySender)
            .setContentText(preview)
            .setStyle(NotificationCompat.BigTextStyle().bigText(preview))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(
                ("msg_$cleanSender").hashCode(),
                notif
            )
        }
    }

    fun notifyNewListing(
        context: Context,
        serverId: Int,
        title: String,
        priceText: String,
        mode: String,
        sellerEmail: String,
        sellerName: String,
        createdAt: Long
    ) {
        val session = Session(context)
        if (!session.isLoggedIn) return
        val me = Repo.getUser(context, session.userId) ?: return
        val cleanSeller = sellerEmail.trim().lowercase()
        if (cleanSeller.isNotBlank() && cleanSeller == me.email.trim().lowercase()) return

        val dedupKey = if (serverId > 0) "item_$serverId" else "item_${cleanSeller}_${title.trim()}_$createdAt"
        if (session.hasNotifiedKey(dedupKey)) return
        session.markNotifiedKey(dedupKey)
        if (serverId > session.lastSeenMaxItemId) {
            session.lastSeenMaxItemId = serverId
        }
        if (createdAt > session.lastNotifiedItemTime) {
            session.lastNotifiedItemTime = createdAt
        }

        val modeLabel = if (mode.equals("LEND", true) || mode.equals("Lend", true)) "Lend" else "Sell"
        val displaySeller = sellerName.ifBlank { "A student" }
        val notifTitle = "New $modeLabel: $title"
        val notifBody = "$displaySeller posted • $priceText"

        val inserted = Repo.addNotificationIfNew(
            context = context,
            notifKey = dedupKey,
            type = AppNotification.TYPE_ITEM,
            title = notifTitle,
            body = notifBody,
            refId = serverId.toString(),
            peerEmail = cleanSeller,
            isRead = false,
            createdAt = createdAt
        )
        if (!inserted) return

        onNotificationCountChanged?.invoke()
        if (!hasPostPermission(context)) return

        ensureChannels(context)
        val detailIntent = Intent(context, ItemDetails::class.java).apply {
            putExtra(ItemDetails.EXTRA_SERVER_ID, serverId)
        }
        val pendingIntent = TaskStackBuilder.create(context).run {
            addNextIntentWithParentStack(detailIntent)
            getPendingIntent(
                dedupKey.hashCode(),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notif = NotificationCompat.Builder(context, CHANNEL_LISTINGS)
            .setSmallIcon(R.drawable.ic_notifications)
            .setColor(0xFF12306B.toInt())
            .setContentTitle(notifTitle)
            .setContentText(notifBody)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context).notify(
                dedupKey.hashCode(),
                notif
            )
        }
    }
}
