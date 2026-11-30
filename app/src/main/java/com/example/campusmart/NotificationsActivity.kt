package com.example.campusmart

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.example.campusmart.data.AppNotification
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui
import com.google.android.material.card.MaterialCardView

class NotificationsActivity : BaseActivity() {

    private lateinit var container: LinearLayout
    private lateinit var tvEmpty: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_notifications)
        if (!requireLogin()) return

        container = findViewById(R.id.llNotifications)
        tvEmpty = findViewById(R.id.tvEmptyNotifications)

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.tvMarkAllRead).setOnClickListener {
            Repo.markAllNotificationsRead(this)
            render()
            toast("All notifications marked as read")
        }

        render()
    }

    override fun onResume() {
        super.onResume()
        NotificationHelper.onNotificationCountChanged = {
            runOnUiThread {
                if (!isFinishing) render()
            }
        }
        render()
        Repo.syncWithCloud(this) {
            if (!isFinishing) render()
        }
    }

    override fun onPause() {
        super.onPause()
        NotificationHelper.onNotificationCountChanged = null
    }

    private fun render() {
        val list = Repo.getNotifications(this)
        container.removeAllViews()

        if (list.isEmpty()) {
            tvEmpty.visibility = View.VISIBLE
            return
        }
        tvEmpty.visibility = View.GONE

        list.forEach { item ->
            container.addView(buildCard(item))
        }
    }

    private fun buildCard(item: AppNotification): View {
        val card = MaterialCardView(this).apply {
            radius = dp(14).toFloat()
            cardElevation = 0f
            setCardBackgroundColor(if (item.isRead) Color.WHITE else Color.parseColor("#EEF4FF"))
            strokeWidth = dp(1)
            strokeColor = Color.parseColor(if (item.isRead) "#ECEFF3" else "#C7DBFF")
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(14), dp(14), dp(14), dp(14))
        }

        val iconCircle = FrameLayout(this).apply {
            setBackgroundResource(R.drawable.bg_circle_light)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        val icon = ImageView(this).apply {
            setImageResource(
                if (item.type == AppNotification.TYPE_MESSAGE) R.drawable.message_black_png
                else R.drawable.ic_tag
            )
            setColorFilter(Color.parseColor("#12306B"))
            layoutParams = FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER)
        }
        iconCircle.addView(icon)
        row.addView(iconCircle)

        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = dp(12); marginEnd = dp(8) }
        }

        val titleTv = TextView(this).apply {
            text = item.title
            setTextColor(Color.parseColor("#111111"))
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
        }
        val bodyTv = TextView(this).apply {
            text = item.body
            setTextColor(Color.parseColor("#555555"))
            textSize = 13f
            maxLines = 2
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        val timeTv = TextView(this).apply {
            text = Ui.timeAgo(item.createdAt)
            setTextColor(Color.parseColor("#888888"))
            textSize = 11f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
        }

        textCol.addView(titleTv)
        textCol.addView(bodyTv)
        textCol.addView(timeTv)
        row.addView(textCol)

        if (!item.isRead) {
            val dot = View(this).apply {
                setBackgroundResource(R.drawable.bg_badge_red)
                layoutParams = LinearLayout.LayoutParams(dp(10), dp(10))
            }
            row.addView(dot)
        }

        card.addView(row)
        card.setOnClickListener {
            openNotification(item)
        }
        return card
    }

    private fun openNotification(item: AppNotification) {
        Repo.markAllNotificationsRead(this)
        if (item.type == AppNotification.TYPE_MESSAGE && item.peerEmail.isNotBlank()) {
            startActivity(
                Intent(this, ChatDetail::class.java)
                    .putExtra(ChatDetail.EXTRA_PEER_EMAIL, item.peerEmail)
            )
        } else {
            val serverId = item.refId.toIntOrNull() ?: 0
            startActivity(
                Intent(this, ItemDetails::class.java)
                    .putExtra(ItemDetails.EXTRA_SERVER_ID, serverId)
            )
        }
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()
}
