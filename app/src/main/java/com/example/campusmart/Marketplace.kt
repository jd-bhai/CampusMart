package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Marketplace : BaseActivity() {

    private var mode: String = Listing.MODE_SELL
    private var filter: String = FILTER_ALL
    private var emptyStateShown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_marketplace)
        if (!requireLogin()) return

        filter = intent.getStringExtra(EXTRA_FILTER) ?: FILTER_ALL
        mode = intent.getStringExtra(EXTRA_MODE) ?: Listing.MODE_SELL
        if (mode != Listing.MODE_LEND) mode = Listing.MODE_SELL

        findViewById<TextView>(R.id.tvTitle).text = when (filter) {
            FILTER_MINE -> "My listings"
            FILTER_SAVED -> "Saved items"
            else -> "Marketplace"
        }

        findViewById<View>(R.id.layoutSearch).setOnClickListener { open(Search::class.java) }
        findViewById<View>(R.id.tabBuy).setOnClickListener {
            mode = Listing.MODE_SELL
            render()
        }
        findViewById<View>(R.id.tabBorrow).setOnClickListener {
            mode = Listing.MODE_LEND
            render()
        }

        wireBottomNav()
        render()
    }

    override fun onResume() {
        super.onResume()
        if (session.isLoggedIn) {
            render()
            Repo.syncWithCloud(this) { render() }
        }
    }

    private fun render() {
        val sellerId = if (filter == FILTER_MINE) session.userId else null
        val savedBy = if (filter == FILTER_SAVED) session.userId else null
        val modeFilter = if (filter == FILTER_ALL) mode else null

        val listings = Repo.searchListings(
            this,
            mode = modeFilter,
            sellerId = sellerId,
            savedBy = savedBy,
            limit = 8
        )

        val cardIds = intArrayOf(
            R.id.cardItem1, R.id.cardItem2, R.id.cardItem3, R.id.cardItem4,
            R.id.cardItem5, R.id.cardItem6, R.id.cardItem7, R.id.cardItem8
        )
        cardIds.forEachIndexed { index, cardId ->
            Ui.bindListingCard(findViewById(cardId), listings.getOrNull(index)) { openItem(it.id) }
        }

        val active = filter == FILTER_ALL
        Ui.styleTab(findViewById(R.id.tabBuy), active && mode == Listing.MODE_SELL)
        Ui.styleTab(findViewById(R.id.tabBorrow), active && mode == Listing.MODE_LEND)

        if (listings.isEmpty() && !emptyStateShown) {
            emptyStateShown = true
            toast(
                when (filter) {
                    FILTER_MINE -> "You have not posted any items yet"
                    FILTER_SAVED -> "You have not saved any items yet"
                    else -> "No items here yet"
                }
            )
        }
    }

    private fun openItem(id: Long) {
        startActivity(Intent(this, ItemDetails::class.java).putExtra(ItemDetails.EXTRA_ID, id))
    }

    companion object {
        const val EXTRA_FILTER = "extra_filter"
        const val EXTRA_MODE = "extra_mode"
        const val FILTER_ALL = "all"
        const val FILTER_MINE = "mine"
        const val FILTER_SAVED = "saved"
    }
}
