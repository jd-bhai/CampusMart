package com.example.campusmart

import android.content.Context
import com.android.volley.DefaultRetryPolicy
import com.android.volley.Request
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session
import com.example.campusmart.data.User
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import org.json.JSONObject
import java.net.URLEncoder

/**
 * Real-time Cross-Device Messaging, Presence (Active Status), and Feed Alert Manager
 * using Firebase Realtime Database + Cloud PHP/MySQL fallback (`chat_api.php`).
 */
object FirebaseChatManager {

    const val FIREBASE_DB_URL = "https://campusmart-4d4a5-default-rtdb.firebaseio.com"

    @Volatile
    var serverTimeOffsetMs: Long = 0L
        private set

    private var offsetListenerAttached = false
    private var globalUserChatsListener: ValueEventListener? = null
    private var globalUserChatsKey: String? = null
    private var globalFeedListener: ValueEventListener? = null

    fun firebaseDb(): FirebaseDatabase? = runCatching {
        FirebaseDatabase.getInstance(FIREBASE_DB_URL)
    }.getOrElse {
        runCatching { FirebaseDatabase.getInstance() }.getOrNull()
    }

    fun serverTimeNow(): Long = System.currentTimeMillis() + serverTimeOffsetMs

    fun initServerTimeOffset() {
        if (offsetListenerAttached) return
        val db = firebaseDb() ?: return
        offsetListenerAttached = true
        runCatching {
            db.getReference(".info/serverTimeOffset").addValueEventListener(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    serverTimeOffsetMs = snapshot.getValue(Long::class.java) ?: 0L
                }

                override fun onCancelled(error: DatabaseError) {}
            })
        }
    }

    fun cleanEmailKey(email: String): String =
        email.trim().lowercase().replace(Regex("[^a-z0-9]"), "_")

    fun roomKeyFor(emailA: String, emailB: String): String {
        val a = emailA.trim().lowercase()
        val b = emailB.trim().lowercase()
        return if (a <= b) "${a}__${b}" else "${b}__${a}"
    }

    fun firebaseRoomKeyFor(emailA: String, emailB: String): String {
        val a = cleanEmailKey(emailA)
        val b = cleanEmailKey(emailB)
        return if (a <= b) "${a}__${b}" else "${b}__${a}"
    }

    // ========================================================================
    // 1. REAL-TIME PRESENCE (Active now / Active Xm ago / Offline)
    // ========================================================================

    fun setPresence(email: String, online: Boolean) {
        val clean = email.trim().lowercase()
        if (clean.isBlank()) return
        val db = firebaseDb() ?: return
        initServerTimeOffset()
        val ref = db.getReference("presence").child(cleanEmailKey(clean))

        runCatching {
            if (online) {
                ref.onDisconnect().setValue(
                    mapOf(
                        "online" to false,
                        "lastSeen" to ServerValue.TIMESTAMP
                    )
                )
            }
            ref.setValue(
                mapOf(
                    "online" to online,
                    "lastSeen" to ServerValue.TIMESTAMP
                )
            )
        }
    }

    fun attachPresenceListener(
        peerEmail: String,
        onStatusChanged: (online: Boolean, lastSeenMs: Long) -> Unit
    ): ValueEventListener? {
        val clean = peerEmail.trim().lowercase()
        if (clean.isBlank()) return null
        val db = firebaseDb() ?: return null
        initServerTimeOffset()
        val ref = db.getReference("presence").child(cleanEmailKey(clean))
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val online = snapshot.child("online").getValue(Boolean::class.java) ?: false
                val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java) ?: 0L
                onStatusChanged(online, lastSeen)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        runCatching { ref.addValueEventListener(listener) }
        return listener
    }

    fun detachPresenceListener(peerEmail: String?, listener: ValueEventListener?) {
        if (peerEmail.isNullOrBlank() || listener == null) return
        val db = firebaseDb() ?: return
        runCatching {
            db.getReference("presence").child(cleanEmailKey(peerEmail)).removeEventListener(listener)
        }
    }

    fun formatActiveStatus(online: Boolean, lastSeenMs: Long): String {
        if (online) return "Active now"
        if (lastSeenMs <= 0L) return "Offline"
        val diff = (serverTimeNow() - lastSeenMs).coerceAtLeast(0L)
        return when {
            diff < 60_000L -> "Active just now"
            diff < 3_600_000L -> "Active ${diff / 60_000L}m ago"
            diff < 86_400_000L -> "Active ${diff / 3_600_000L}h ago"
            else -> "Active ${diff / 86_400_000L}d ago"
        }
    }

    // ========================================================================
    // 2. USER PROFILE & FEED ALERTS IN FIREBASE
    // ========================================================================

    fun publishUserToFirebase(user: User) {
        if (user.email.isBlank()) return
        val db = firebaseDb() ?: return
        val key = cleanEmailKey(user.email)
        val map = mapOf(
            "email" to user.email.trim().lowercase(),
            "name" to user.displayName,
            "rollNo" to user.rollNo,
            "department" to user.department,
            "university" to user.university,
            "phone" to user.phone,
            "address" to user.address,
            "batch" to user.batch,
            "dp" to (user.avatarPath?.takeIf { !it.startsWith("/") } ?: "")
        )
        runCatching {
            db.getReference("users").child(key).setValue(map)
        }
    }

    fun publishFeedAlert(
        serverId: Int,
        title: String,
        priceText: String,
        mode: String,
        sellerEmail: String,
        sellerName: String
    ) {
        val db = firebaseDb() ?: return
        val key = if (serverId > 0) "item_$serverId" else "item_${System.currentTimeMillis()}_${cleanEmailKey(sellerEmail)}"
        val data = mapOf(
            "serverId" to serverId,
            "title" to title,
            "priceText" to priceText,
            "mode" to mode,
            "sellerEmail" to sellerEmail.trim().lowercase(),
            "sellerName" to sellerName,
            "createdAt" to ServerValue.TIMESTAMP
        )
        runCatching {
            db.getReference("feed_alerts").child(key).setValue(data)
        }
    }

    // ========================================================================
    // 3. GLOBAL LIVE NOTIFICATION LISTENERS (Messages + New Item Posts)
    // ========================================================================

    fun startGlobalListeners(context: Context, myEmail: String) {
        val cleanMe = myEmail.trim().lowercase()
        if (cleanMe.isBlank()) return
        val db = firebaseDb() ?: return
        val appCtx = context.applicationContext
        initServerTimeOffset()

        val session = Session(appCtx)
        if (session.lastNotifiedMsgTime == 0L) {
            session.lastNotifiedMsgTime = serverTimeNow()
        }
        if (session.lastNotifiedItemTime == 0L) {
            session.lastNotifiedItemTime = serverTimeNow()
        }

        val myKey = cleanEmailKey(cleanMe)
        if (globalUserChatsKey != myKey || globalUserChatsListener == null) {
            stopGlobalListeners()
            globalUserChatsKey = myKey

            val chatsRef = db.getReference("user_chats").child(myKey)
            val chatsListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val lastWatermark = Session(appCtx).lastNotifiedMsgTime
                    for (child in snapshot.children) {
                        val peerEmail = child.child("peerEmail").getValue(String::class.java).orEmpty().trim().lowercase()
                        val peerName = child.child("peerName").getValue(String::class.java).orEmpty()
                        val lastMsg = child.child("lastMessage").getValue(String::class.java).orEmpty()
                        val lastTime = child.child("lastTime").getValue(Long::class.java) ?: 0L
                        val lastSenderEmail = child.child("lastSenderEmail").getValue(String::class.java).orEmpty().trim().lowercase()

                        if (peerEmail.isBlank() || lastTime <= lastWatermark) continue
                        if (lastSenderEmail.isNotBlank() && lastSenderEmail == cleanMe) continue
                        if (peerEmail == cleanMe) continue

                        val msgKey = "${lastTime}_${cleanEmailKey(peerEmail)}"
                        NotificationHelper.notifyIncomingMessage(
                            context = appCtx,
                            msgKey = msgKey,
                            senderEmail = peerEmail,
                            senderName = peerName,
                            messageText = lastMsg,
                            createdAt = lastTime
                        )
                        // Also pull cloud messages so Chats / ChatDetail stays synced
                        syncCloudMessages(appCtx, cleanMe, peerEmail)
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            globalUserChatsListener = chatsListener
            runCatching { chatsRef.addValueEventListener(chatsListener) }

            val feedRef = db.getReference("feed_alerts").orderByChild("createdAt").limitToLast(20)
            val feedListener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val itemWatermark = Session(appCtx).lastNotifiedItemTime
                    for (child in snapshot.children) {
                        val serverId = (child.child("serverId").getValue(Long::class.java) ?: 0L).toInt()
                        val title = child.child("title").getValue(String::class.java).orEmpty()
                        val priceText = child.child("priceText").getValue(String::class.java).orEmpty()
                        val mode = child.child("mode").getValue(String::class.java).orEmpty()
                        val sellerEmail = child.child("sellerEmail").getValue(String::class.java).orEmpty().trim().lowercase()
                        val sellerName = child.child("sellerName").getValue(String::class.java).orEmpty()
                        val createdAt = child.child("createdAt").getValue(Long::class.java) ?: 0L

                        if (title.isBlank() || createdAt <= itemWatermark) continue
                        if (sellerEmail == cleanMe) continue

                        NotificationHelper.notifyNewListing(
                            context = appCtx,
                            serverId = serverId,
                            title = title,
                            priceText = priceText,
                            mode = mode,
                            sellerEmail = sellerEmail,
                            sellerName = sellerName,
                            createdAt = createdAt
                        )
                        // Sync item into SQLite so tapping notification opens it cleanly
                        Repo.syncWithCloud(appCtx)
                    }
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            globalFeedListener = feedListener
            runCatching { feedRef.addValueEventListener(feedListener) }
        }
    }

    fun stopGlobalListeners() {
        val db = firebaseDb()
        val key = globalUserChatsKey
        val cListener = globalUserChatsListener
        val fListener = globalFeedListener
        if (db != null) {
            if (key != null && cListener != null) {
                runCatching { db.getReference("user_chats").child(key).removeEventListener(cListener) }
            }
            if (fListener != null) {
                runCatching { db.getReference("feed_alerts").removeEventListener(fListener) }
            }
        }
        globalUserChatsKey = null
        globalUserChatsListener = null
        globalFeedListener = null
    }

    // ========================================================================
    // 4. SEND & SYNC CROSS-DEVICE MESSAGES
    // ========================================================================

    fun sendCrossDeviceMessage(
        context: Context,
        sender: User,
        receiver: User,
        text: String,
        localImagePath: String? = null,
        createdAt: Long = System.currentTimeMillis(),
        onSynced: (() -> Unit)? = null
    ) {
        val senderEmail = sender.email.trim().lowercase()
        val receiverEmail = receiver.email.trim().lowercase()
        if (senderEmail.isBlank() || receiverEmail.isBlank()) return

        val base64Image = ImageStore.fileToBase64(localImagePath)

        val queue = Volley.newRequestQueue(context.applicationContext)
        val req = object : StringRequest(
            Request.Method.POST,
            "${CampusMartRepository.BASE_URL}/chat_api.php?action=send",
            { response ->
                var savedImageName = ""
                runCatching {
                    val obj = JSONObject(response.trim())
                    savedImageName = obj.optString("image", "")
                }
                pushMessageToFirebaseNodes(sender, receiver, text, savedImageName, createdAt)
                onSynced?.invoke()
            },
            { _ ->
                pushMessageToFirebaseNodes(sender, receiver, text, "", createdAt)
                onSynced?.invoke()
            }
        ) {
            override fun getParams(): MutableMap<String, String> {
                return hashMapOf(
                    "action" to "send",
                    "sender_email" to senderEmail,
                    "sender_name" to sender.displayName,
                    "receiver_email" to receiverEmail,
                    "receiver_name" to receiver.displayName,
                    "text" to text,
                    "image" to base64Image,
                    "created_at" to createdAt.toString()
                )
            }
        }
        req.retryPolicy = DefaultRetryPolicy(15000, 1, 1f)
        queue.add(req)

        if (base64Image.isEmpty()) {
            pushMessageToFirebaseNodes(sender, receiver, text, "", createdAt)
        }
    }

    private fun pushMessageToFirebaseNodes(
        sender: User,
        receiver: User,
        text: String,
        remoteImageName: String,
        createdAt: Long
    ) {
        val db = firebaseDb() ?: return
        val fbRoomKey = firebaseRoomKeyFor(sender.email, receiver.email)
        val msgKey = "${createdAt}_${cleanEmailKey(sender.email)}"
        val senderEmail = sender.email.trim().lowercase()
        val receiverEmail = receiver.email.trim().lowercase()

        val msgData = mapOf(
            "msgKey" to msgKey,
            "senderEmail" to senderEmail,
            "senderName" to sender.displayName,
            "receiverEmail" to receiverEmail,
            "receiverName" to receiver.displayName,
            "text" to text,
            "image" to remoteImageName,
            "createdAt" to createdAt
        )

        runCatching {
            db.getReference("chats").child(fbRoomKey).child("messages").child(msgKey).setValue(msgData)

            val preview = if (text.isNotBlank()) text else "📷 Photo"
            val senderKey = cleanEmailKey(senderEmail)
            val receiverKey = cleanEmailKey(receiverEmail)

            db.getReference("user_chats").child(senderKey).child(receiverKey).setValue(
                mapOf(
                    "peerEmail" to receiverEmail,
                    "peerName" to receiver.displayName,
                    "lastSenderEmail" to senderEmail,
                    "lastMessage" to preview,
                    "lastTime" to createdAt
                )
            )
            db.getReference("user_chats").child(receiverKey).child(senderKey).setValue(
                mapOf(
                    "peerEmail" to senderEmail,
                    "peerName" to sender.displayName,
                    "lastSenderEmail" to senderEmail,
                    "lastMessage" to preview,
                    "lastTime" to createdAt
                )
            )
        }
    }

    fun attachRoomListener(
        context: Context,
        me: User,
        peer: User,
        onNewMessagesMerged: () -> Unit
    ): ValueEventListener? {
        val db = firebaseDb() ?: return null
        val fbRoomKey = firebaseRoomKeyFor(me.email, peer.email)
        val ref = db.getReference("chats").child(fbRoomKey).child("messages")

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                var changed = false
                for (child in snapshot.children) {
                    val senderEmail = child.child("senderEmail").getValue(String::class.java).orEmpty()
                    val senderName = child.child("senderName").getValue(String::class.java).orEmpty()
                    val receiverEmail = child.child("receiverEmail").getValue(String::class.java).orEmpty()
                    val receiverName = child.child("receiverName").getValue(String::class.java).orEmpty()
                    val text = child.child("text").getValue(String::class.java).orEmpty()
                    val image = child.child("image").getValue(String::class.java).orEmpty()
                    val createdAt = child.child("createdAt").getValue(Long::class.java) ?: System.currentTimeMillis()

                    if (senderEmail.isNotBlank() && receiverEmail.isNotBlank()) {
                        if (Repo.mergeRemoteChatMessage(
                                context,
                                senderEmail,
                                senderName,
                                receiverEmail,
                                receiverName,
                                text,
                                image,
                                createdAt
                            )
                        ) {
                            changed = true
                        }
                    }
                }
                if (changed) onNewMessagesMerged()
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        runCatching { ref.addValueEventListener(listener) }
        return listener
    }

    fun detachRoomListener(me: User?, peer: User?, listener: ValueEventListener?) {
        if (me == null || peer == null || listener == null) return
        val db = firebaseDb() ?: return
        val fbRoomKey = firebaseRoomKeyFor(me.email, peer.email)
        runCatching {
            db.getReference("chats").child(fbRoomKey).child("messages").removeEventListener(listener)
        }
    }

    fun syncCloudMessages(
        context: Context,
        myEmail: String,
        peerEmail: String? = null,
        onComplete: (() -> Unit)? = null
    ) {
        if (myEmail.isBlank()) {
            onComplete?.invoke()
            return
        }
        val cleanMe = myEmail.trim().lowercase()
        val url = if (!peerEmail.isNullOrBlank()) {
            val rk = URLEncoder.encode(roomKeyFor(cleanMe, peerEmail), "UTF-8")
            "${CampusMartRepository.BASE_URL}/chat_api.php?action=get&room_key=$rk"
        } else {
            val ue = URLEncoder.encode(cleanMe, "UTF-8")
            "${CampusMartRepository.BASE_URL}/chat_api.php?action=get&user_email=$ue"
        }

        val queue = Volley.newRequestQueue(context.applicationContext)
        val req = StringRequest(
            Request.Method.GET,
            url,
            { response ->
                runCatching {
                    val obj = JSONObject(response.trim())
                    val arr = obj.optJSONArray("messages")
                    val session = Session(context)
                    val watermark = session.lastNotifiedMsgTime
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val m = arr.getJSONObject(i)
                            val sEmail = m.optString("sender_email", "")
                            val sName = m.optString("sender_name", "")
                            val rEmail = m.optString("receiver_email", "")
                            val rName = m.optString("receiver_name", "")
                            val txt = m.optString("text", "")
                            val img = m.optString("image", "")
                            val ts = m.optLong("created_at", System.currentTimeMillis())

                            val isNew = Repo.mergeRemoteChatMessage(
                                context = context,
                                senderEmail = sEmail,
                                senderName = sName,
                                receiverEmail = rEmail,
                                receiverName = rName,
                                text = txt,
                                image = img,
                                createdAt = ts
                            )
                            if (isNew && !sEmail.equals(cleanMe, true) && ts > watermark) {
                                val mk = "${ts}_${cleanEmailKey(sEmail)}"
                                NotificationHelper.notifyIncomingMessage(
                                    context = context,
                                    msgKey = mk,
                                    senderEmail = sEmail,
                                    senderName = sName,
                                    messageText = txt,
                                    createdAt = ts
                                )
                            }
                        }
                    }
                }
                onComplete?.invoke()
            },
            { _ ->
                onComplete?.invoke()
            }
        )
        req.retryPolicy = DefaultRetryPolicy(12000, 1, 1f)
        queue.add(req)
    }
}
