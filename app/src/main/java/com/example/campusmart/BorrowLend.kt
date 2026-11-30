package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class BorrowLend : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_borrow_lend)
        if (!requireLogin()) return

        render()

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.layoutSearch).setOnClickListener { open(Search::class.java) }

        wireBottomNav()
    }

    override fun onResume() {
        super.onResume()
        if (session.isLoggedIn) {
            render()
            Repo.syncWithCloud(this) { render() }
        }
    }

    private fun render() {
        val listings = Repo.searchListings(this, mode = Listing.MODE_LEND, limit = 4)
        val cardIds = intArrayOf(R.id.cardItem1, R.id.cardItem2, R.id.cardItem3, R.id.cardItem4)
        cardIds.forEachIndexed { index, cardId ->
            Ui.bindListingCard(findViewById(cardId), listings.getOrNull(index)) { openItem(it.id) }
        }
    }

    private fun openItem(id: Long) {
        startActivity(Intent(this, ItemDetails::class.java).putExtra(ItemDetails.EXTRA_ID, id))
    }
}
