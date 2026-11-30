package com.example.campusmart

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.WindowInsetsCompat
import com.example.campusmart.data.CampusDb
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.Message
import com.example.campusmart.data.PhotoPicker
import com.example.campusmart.data.Repo
import com.example.campusmart.data.User
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui
import com.google.android.material.card.MaterialCardView
import com.google.firebase.database.ValueEventListener

class ChatDetail : BaseActivity() {

    private var chatId: Long = 0L
    private var peerId: Long = 0L
    private var peer: User? = null
    private var lastRenderedCount: Int = -1

    private var peerOnline: Boolean = false
    private var peerLastSeenMs: Long = 0L

    private lateinit var messagesContainer: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var photoPicker: PhotoPicker
    private lateinit var tvStatus: TextView
    private lateinit var viewOnlineDot: View

    private var firebaseListener: ValueEventListener? = null
    private var presenceListener: ValueEventListener? = null
    private val handler = Handler(Looper.getMainLooper())

    private val pollRunnable = object : Runnable {
        override fun run() {
            val me = currentUser()
            val other = peer
            if (!isFinishing && me != null && other != null) {
                FirebaseChatManager.syncCloudMessages(this@ChatDetail, me.email, other.email) {
                    if (!isFinishing) {
                        val currentCount = Repo.getMessages(this@ChatDetail, chatId).size
                        if (currentCount != lastRenderedCount) {
                            renderMessages()
                        }
                    }
                }
                refreshPresenceText()
                handler.postDelayed(this, 3000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_chat_detail)
        if (!requireLogin()) return

        chatId = intent.getLongExtra(EXTRA_CHAT_ID, 0L)
        peerId = intent.getLongExtra(EXTRA_PEER_ID, 0L)
        val peerEmailExtra = intent.getStringExtra(EXTRA_PEER_EMAIL).orEmpty().trim().lowercase()
        val peerNameExtra = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty()

        // If launched from a popup notification or Notifications screen via email
        if (peerId <= 0L && peerEmailExtra.isNotBlank()) {
            val existingPeer = Repo.findUserByEmail(this, peerEmailExtra)
            peerId = existingPeer?.id ?: Repo.ensureUserByEmail(
                CampusDb.get(this).writableDatabase,
                peerEmailExtra,
                peerNameExtra
            )
        }

        if (chatId <= 0L && peerId > 0L) {
            chatId = Repo.getOrCreateChat(this, session.userId, peerId, null)
        }
        if (chatId <= 0L) {
            toast("Conversation not found")
            finish()
            return
        }

        peer = when {
            peerId > 0L -> Repo.getUser(this, peerId)
            else -> Repo.getChatThreads(this, session.userId).firstOrNull { it.id == chatId }?.peer
        }

        messagesContainer = findViewById(R.id.llMessages)
        scroll = findViewById(R.id.scrollViewChat)
        tvStatus = findViewById(R.id.tvStatus)
        viewOnlineDot = findViewById(R.id.viewOnlineDot)

        findViewById<View>(R.id.ivBack).setOnClickListener {
            if (isTaskRoot) {
                startActivity(Intent(this, Home::class.java))
            }
            finish()
        }

        peer?.let { user ->
            findViewById<TextView>(R.id.tvUserName).text = user.displayName
            refreshPresenceText()
            Ui.loadAvatar(findViewById(R.id.ivAvatar), user.avatarPath)

            val openPeerProfile = View.OnClickListener {
                startActivity(
                    Intent(this, Profile::class.java)
                        .putExtra(Profile.EXTRA_USER_ID, user.id)
                )
            }
            findViewById<View>(R.id.layoutAvatar).setOnClickListener(openPeerProfile)
            findViewById<View>(R.id.tvUserName).setOnClickListener(openPeerProfile)
        }

        photoPicker = PhotoPicker(this, "Send a photo") { path ->
            Repo.sendMessage(this, chatId, session.userId, "", path)
            renderMessages()
        }
        findViewById<View>(R.id.ivAttach).setOnClickListener { photoPicker.showChooser() }

        val messageField = findViewById<EditText>(R.id.etMessage)
        findViewById<View>(R.id.btnSend).setOnClickListener {
            val text = messageField.text.toString().trim()
            if (text.isEmpty()) {
                toast("Type a message first")
                return@setOnClickListener
            }
            Repo.sendMessage(this, chatId, session.userId, text)
            messageField.setText("")
            renderMessages()
        }

        renderMessages()
    }

    override fun onResume() {
        super.onResume()
        val me = currentUser()
        val other = peer
        NotificationHelper.activeChatPeerEmail = other?.email

        if (me != null && other != null) {
            firebaseListener = FirebaseChatManager.attachRoomListener(this, me, other) {
                if (!isFinishing) renderMessages()
            }
            presenceListener = FirebaseChatManager.attachPresenceListener(other.email) { online, lastSeen ->
                peerOnline = online
                peerLastSeenMs = lastSeen
                runOnUiThread {
                    if (!isFinishing) refreshPresenceText()
                }
            }
            handler.removeCallbacks(pollRunnable)
            handler.post(pollRunnable)
        }
    }

    override fun onPause() {
        super.onPause()
        NotificationHelper.activeChatPeerEmail = null
        handler.removeCallbacks(pollRunnable)
        FirebaseChatManager.detachRoomListener(currentUser(), peer, firebaseListener)
        FirebaseChatManager.detachPresenceListener(peer?.email, presenceListener)
        firebaseListener = null
        presenceListener = null
    }

    private fun refreshPresenceText() {
        val statusText = FirebaseChatManager.formatActiveStatus(peerOnline, peerLastSeenMs)
        val uni = peer?.university.orEmpty()
        tvStatus.text = listOf(uni, statusText)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
        viewOnlineDot.visibility = if (peerOnline) View.VISIBLE else View.GONE
    }

    override fun onInsetsApplied(insets: WindowInsetsCompat, bottomInset: Int) {
        val list = findViewById<ScrollView?>(R.id.scrollViewChat) ?: return
        list.post { list.fullScroll(View.FOCUS_DOWN) }
    }

    private fun renderMessages() {
        val messages = Repo.getMessages(this, chatId)
        lastRenderedCount = messages.size
        messagesContainer.removeAllViews()

        val dateChip = TextView(this).apply {
            text = "Today"
            setTextColor(Color.parseColor("#777777"))
            textSize = 12f
            setBackgroundResource(R.drawable.bg_date_chip)
            setPadding(dp(16), dp(4), dp(16), dp(4))
        }
        messagesContainer.addView(
            dateChip,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        )

        if (messages.isEmpty()) {
            val hint = TextView(this).apply {
                text = "Say hello to ${peer?.displayName ?: "your classmate"} 👋"
                setTextColor(Color.parseColor("#888888"))
                textSize = 13f
                gravity = Gravity.CENTER
            }
            messagesContainer.addView(
                hint,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(28) }
            )
        }

        messages.forEach { addBubble(it) }

        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    private fun addBubble(message: Message) {
        val mine = message.senderId == session.userId

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (mine) Gravity.END else Gravity.START
        }

        if (!message.imagePath.isNullOrBlank()) {
            val card = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                setCardBackgroundColor(Color.parseColor("#FFFFFF"))
            }
            val image = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
            }
            card.addView(
                image,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            column.addView(
                card,
                LinearLayout.LayoutParams(dp(200), dp(200))
            )
            ImageStore.load(image, message.imagePath, R.drawable.item_placeholder_png)
        }

        if (message.text.isNotBlank()) {
            val bubble = TextView(this).apply {
                text = message.text
                setTextColor(if (mine) Color.WHITE else Color.parseColor("#111111"))
                textSize = 14f
                setBackgroundResource(
                    if (mine) R.drawable.bg_bubble_sent else R.drawable.bg_bubble_received
                )
                setPadding(dp(14), dp(14), dp(14), dp(14))
                maxWidth = (resources.displayMetrics.widthPixels * 0.78f).toInt()
            }
            column.addView(
                bubble,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { if (!message.imagePath.isNullOrBlank()) topMargin = dp(4) }
            )
        }

        val time = TextView(this).apply {
            text = Ui.clock(message.createdAt)
            setTextColor(Color.parseColor("#888888"))
            textSize = 11f
            setPadding(dp(4), dp(4), 0, 0)
        }
        column.addView(time)

        messagesContainer.addView(
            column,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        )
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_CHAT_ID = "extra_chat_id"
        const val EXTRA_PEER_ID = "extra_peer_id"
        const val EXTRA_PEER_EMAIL = "extra_peer_email"
        const val EXTRA_PEER_NAME = "extra_peer_name"
    }
}
