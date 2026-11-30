package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Home : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_home)
        if (!requireLogin()) return

        val user = currentUser()
        findViewById<TextView>(R.id.tvLocation).text =
            user?.university?.takeIf { it.isNotBlank() } ?: "Your campus"

        Repo.ensureDemoChats(this, session.userId)
        renderFeed()

        findViewById<View>(R.id.layoutSearch).setOnClickListener { open(Search::class.java) }
        findViewById<View>(R.id.tvSeeBuySell).setOnClickListener { open(Marketplace::class.java) }
        findViewById<View>(R.id.tvSeeBorrowLend).setOnClickListener { open(BorrowLend::class.java) }

        findViewById<View>(R.id.cardBuy).setOnClickListener { open(Marketplace::class.java) }
        findViewById<View>(R.id.cardSell).setOnClickListener { open(ListItem::class.java) }
        findViewById<View>(R.id.cardBorrow).setOnClickListener { open(BorrowLend::class.java) }
        findViewById<View>(R.id.cardLend).setOnClickListener {
            open(ListItem::class.java) { it.putExtra(ListItem.EXTRA_MODE, Listing.MODE_LEND) }
        }

        wireBottomNav()
    }

    override fun onResume() {
        super.onResume()
        if (session.isLoggedIn) {
            renderFeed()
            Repo.syncWithCloud(this) { renderFeed() }
        }
    }

    private fun renderFeed() {
        val forSale = Repo.searchListings(this, mode = Listing.MODE_SELL, limit = 2)
        val toLend = Repo.searchListings(this, mode = Listing.MODE_LEND, limit = 2)

        Ui.bindListingCard(findViewById(R.id.cardBuySell1), forSale.getOrNull(0)) { openItem(it.id) }
        Ui.bindListingCard(findViewById(R.id.cardBuySell2), forSale.getOrNull(1)) { openItem(it.id) }
        Ui.bindListingCard(findViewById(R.id.cardBorrowLend1), toLend.getOrNull(0)) { openItem(it.id) }
        Ui.bindListingCard(findViewById(R.id.cardBorrowLend2), toLend.getOrNull(1)) { openItem(it.id) }
    }

    private fun openItem(id: Long) {
        startActivity(Intent(this, ItemDetails::class.java).putExtra(ItemDetails.EXTRA_ID, id))
    }
}
