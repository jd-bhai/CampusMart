package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class MyProfile : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_my_profile)
        if (!requireLogin()) return

        findViewById<View>(R.id.cardEditProfile).setOnClickListener { open(EditProfile::class.java) }
        findViewById<View>(R.id.cardMyListings).setOnClickListener {
            open(Marketplace::class.java) {
                it.putExtra(Marketplace.EXTRA_FILTER, Marketplace.FILTER_MINE)
            }
        }
        findViewById<View>(R.id.cardSavedItems).setOnClickListener {
            open(Marketplace::class.java) {
                it.putExtra(Marketplace.EXTRA_FILTER, Marketplace.FILTER_SAVED)
            }
        }
        findViewById<View>(R.id.cardLogout).setOnClickListener {
            currentUser()?.let { user ->
                if (user.email.isNotBlank()) {
                    FirebaseChatManager.setPresence(user.email, false)
                }
            }
            FirebaseChatManager.stopGlobalListeners()
            stopService(Intent(this, CampusMartSyncService::class.java))
            session.signOut()
            openClear(Login::class.java)
        }

        wireBottomNav()
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (session.isLoggedIn) refresh()
    }

    private fun refresh() {
        val user = currentUser() ?: return

        Ui.loadAvatar(findViewById(R.id.ivProfile), user.avatarPath)
        findViewById<TextView>(R.id.tvName).text = user.displayName
        findViewById<TextView>(R.id.tvRollDept).text = listOf(user.rollNo, user.department)
            .filter { it.isNotBlank() }
            .joinToString(" • ")
            .ifBlank { "Complete your profile" }
        findViewById<View>(R.id.layoutVerified).visibility =
            if (user.verified) View.VISIBLE else View.GONE
    }
}
