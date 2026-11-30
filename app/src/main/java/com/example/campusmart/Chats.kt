package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Chats : BaseActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val refreshTick = object : Runnable {
        override fun run() {
            if (!isFinishing && session.isLoggedIn) {
                Repo.syncWithCloud(this@Chats) {
                    if (!isFinishing) renderChats()
                }
                handler.postDelayed(this, 4000L)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_chats)
        if (!requireLogin()) return

        renderChats()
        wireBottomNav()
    }

    override fun onResume() {
        super.onResume()
        if (session.isLoggedIn) {
            renderChats()
            handler.removeCallbacks(refreshTick)
            handler.post(refreshTick)
        }
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(refreshTick)
    }

    private fun renderChats() {
        val threads = Repo.getChatThreads(this, session.userId)
        val cardIds = intArrayOf(
            R.id.cardChat1, R.id.cardChat2, R.id.cardChat3, R.id.cardChat4, R.id.cardChat5
        )
        cardIds.forEachIndexed { index, cardId ->
            Ui.bindChatCard(findViewById(cardId), threads.getOrNull(index)) { thread ->
                startActivity(
                    Intent(this, ChatDetail::class.java)
                        .putExtra(ChatDetail.EXTRA_CHAT_ID, thread.id)
                        .putExtra(ChatDetail.EXTRA_PEER_ID, thread.peer.id)
                )
            }
        }
    }
}
