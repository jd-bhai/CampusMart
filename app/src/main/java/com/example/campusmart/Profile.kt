package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Profile : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_profile)
        if (!requireLogin()) return

        val requestedId = intent.getLongExtra(EXTRA_USER_ID, 0L)
        val user = (if (requestedId > 0) Repo.getUser(this, requestedId) else null)
            ?: currentUser()

        if (user == null) {
            toast("Profile not found")
            finish()
            return
        }

        Ui.loadAvatar(findViewById(R.id.ivProfile), user.avatarPath)
        findViewById<TextView>(R.id.tvName).text = user.displayName
        findViewById<TextView>(R.id.tvRollNumber).text =
            user.rollNo.ifBlank { "Not provided" }
        findViewById<TextView>(R.id.tvDepartment).text =
            user.department.ifBlank { "Not provided" }
        findViewById<TextView>(R.id.tvBatch).text =
            user.batch.ifBlank { "CampusMart student" }
        findViewById<View>(R.id.layoutVerified).visibility =
            if (user.verified) View.VISIBLE else View.GONE

        val firstName = user.name.trim().substringBefore(' ').ifBlank { "student" }
        findViewById<TextView>(R.id.btnMessage).text = "Message $firstName"

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }

        findViewById<View>(R.id.btnMessage).setOnClickListener {
            if (user.id == session.userId) {
                toast("This is your own profile")
                return@setOnClickListener
            }
            val chatId = Repo.getOrCreateChat(this, session.userId, user.id, null)
            startActivity(
                Intent(this, ChatDetail::class.java)
                    .putExtra(ChatDetail.EXTRA_CHAT_ID, chatId)
                    .putExtra(ChatDetail.EXTRA_PEER_ID, user.id)
            )
        }
    }

    companion object {
        const val EXTRA_USER_ID = "extra_user_id"
    }
}
