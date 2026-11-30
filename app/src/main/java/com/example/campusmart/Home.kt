package com.example.campusmart

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Home : BaseActivity() {

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            (application as? CampusMartApp)?.startLiveSyncService()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_home)
        if (!requireLogin()) return

        val user = currentUser()
        findViewById<TextView>(R.id.tvLocation).text =
            user?.university?.takeIf { it.isNotBlank() } ?: "Your campus"

        Repo.ensureDemoChats(this, session.userId)
        renderFeed()
        updateNotificationBadge()
        askNotificationPermissionIfNeeded()

        findViewById<View>(R.id.btnNotifications).setOnClickListener {
            open(NotificationsActivity::class.java)
        }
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
            (application as? CampusMartApp)?.onAppForegrounded()
            NotificationHelper.onNotificationCountChanged = {
                runOnUiThread {
                    if (!isFinishing) updateNotificationBadge()
                }
            }
            renderFeed()
            updateNotificationBadge()
            Repo.syncWithCloud(this) {
                if (!isFinishing) {
                    renderFeed()
                    updateNotificationBadge()
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        NotificationHelper.onNotificationCountChanged = null
    }

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    private fun updateNotificationBadge() {
        val badge = findViewById<TextView?>(R.id.tvNotificationBadge) ?: return
        val unread = Repo.getUnreadNotificationCount(this)
        if (unread > 0) {
            badge.visibility = View.VISIBLE
            badge.text = if (unread > 99) "99+" else unread.toString()
        } else {
            badge.visibility = View.GONE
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
