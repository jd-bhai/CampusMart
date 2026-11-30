package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.TextView
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class SearchResults : BaseActivity() {

    private var currentQuery: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_search_results)
        if (!requireLogin()) return

        val etSearch = findViewById<EditText>(R.id.etSearch)

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.ivClear).setOnClickListener { etSearch.setText("") }
        findViewById<View>(R.id.btnPostRequest).setOnClickListener { open(ListItem::class.java) }

        etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                search(etSearch.text.toString())
                true
            } else {
                false
            }
        }

        val initial = intent.getStringExtra(EXTRA_QUERY).orEmpty()
        etSearch.setText(initial)
        search(initial)
        Repo.syncWithCloud(this) { search(etSearch.text.toString()) }
    }

    private fun search(query: String) {
        currentQuery = query.trim()
        session.addRecentSearch(currentQuery)

        val listing = Repo.searchListings(
            context = this,
            query = currentQuery.ifBlank { null },
            limit = 3
        )

        val cards = listOf(
            R.id.cardResult1 to R.id.btnChat1,
            R.id.cardResult2 to R.id.btnChat2,
            R.id.cardResult3 to R.id.btnChat3
        )

        cards.forEachIndexed { index, (cardId, chatId) ->
            Ui.bindSearchResult(
                card = findViewById(cardId),
                chatButton = findViewById(chatId),
                listing = listing.getOrNull(index),
                onCardClick = { openItem(it.id) },
                onChatClick = { openChat(it) }
            )
        }

        findViewById<TextView>(R.id.tvResultsTitle).text = when {
            currentQuery.isBlank() -> "Try these on campus"
            listing.isEmpty() -> "No matches for \"$currentQuery\""
            else -> "Results for \"$currentQuery\""
        }
    }

    private fun openItem(id: Long) {
        startActivity(Intent(this, ItemDetails::class.java).putExtra(ItemDetails.EXTRA_ID, id))
    }

    private fun openChat(listing: Listing) {
        if (listing.sellerId == session.userId) {
            toast("This is your own listing")
            return
        }
        val chatId = Repo.getOrCreateChat(this, session.userId, listing.sellerId, listing.id)
        startActivity(
            Intent(this, ChatDetail::class.java)
                .putExtra(ChatDetail.EXTRA_CHAT_ID, chatId)
                .putExtra(ChatDetail.EXTRA_PEER_ID, listing.sellerId)
        )
    }

    companion object {
        const val EXTRA_QUERY = "extra_query"
    }
}
