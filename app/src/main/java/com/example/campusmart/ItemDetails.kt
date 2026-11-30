package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.Listing
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class ItemDetails : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_item_details)
        if (!requireLogin()) return

        findViewById<View>(R.id.ivBack).setOnClickListener {
            if (isTaskRoot) {
                startActivity(Intent(this, Home::class.java))
            }
            finish()
        }

        val requestedId = intent.getLongExtra(EXTRA_ID, 0L)
        val requestedServerId = intent.getIntExtra(EXTRA_SERVER_ID, 0)

        val listing = resolveListing(requestedId, requestedServerId)
        if (listing != null) {
            bindListing(listing)
        } else if (requestedServerId > 0) {
            // Opened from a background notification before local SQLite pulled the item
            Repo.syncWithCloud(this) {
                if (isFinishing) return@syncWithCloud
                val synced = Repo.getListingByServerId(this, requestedServerId)
                    ?: Repo.searchListings(this, limit = 1).firstOrNull()
                if (synced != null) {
                    bindListing(synced)
                } else {
                    toast("This item is no longer available")
                    finish()
                }
            }
        } else {
            val fallback = Repo.searchListings(this, limit = 1).firstOrNull()
            if (fallback != null) {
                bindListing(fallback)
            } else {
                toast("This item is no longer available")
                finish()
            }
        }
    }

    private fun resolveListing(requestedId: Long, requestedServerId: Int): Listing? {
        if (requestedId > 0L) return Repo.getListing(this, requestedId)
        if (requestedServerId > 0) return Repo.getListingByServerId(this, requestedServerId)
        return null
    }

    private fun bindListing(listing: Listing) {
        findViewById<TextView>(R.id.tvItemTitle).text = listing.title
        findViewById<TextView>(R.id.tvPrice).text = Ui.priceText(listing)
        findViewById<TextView>(R.id.tvDescription).text =
            listing.description.ifBlank { "No description was provided." }
        findViewById<TextView>(R.id.tvCondition).text =
            listing.condition.ifBlank { "Good" }
        findViewById<TextView>(R.id.tvSellerName).text =
            listing.sellerName.ifBlank { "CampusMart student" }
        findViewById<TextView>(R.id.tvSellerInfo).text = listOf(
            listing.sellerUniversity,
            listing.sellerDepartment
        ).filter { it.isNotBlank() }.joinToString(" - ").ifBlank { "CampusMart student" }

        ImageStore.load(
            findViewById(R.id.ivItemImage),
            listing.coverPath,
            R.drawable.item_placeholder_png
        )
        Ui.imagesIn(findViewById(R.id.cardSeller)).firstOrNull()?.let {
            ImageStore.load(it, listing.sellerAvatar, R.drawable.default_pic_png)
        }

        findViewById<View>(R.id.cardSeller).setOnClickListener {
            startActivity(
                Intent(this, Profile::class.java)
                    .putExtra(Profile.EXTRA_USER_ID, listing.sellerId)
            )
        }

        findViewById<View>(R.id.btnChatSeller).setOnClickListener {
            if (listing.sellerId == session.userId) {
                toast("This is your own listing")
                return@setOnClickListener
            }
            val chatId = Repo.getOrCreateChat(this, session.userId, listing.sellerId, listing.id)
            startActivity(
                Intent(this, ChatDetail::class.java)
                    .putExtra(ChatDetail.EXTRA_CHAT_ID, chatId)
                    .putExtra(ChatDetail.EXTRA_PEER_ID, listing.sellerId)
            )
        }
    }

    companion object {
        const val EXTRA_ID = "extra_listing_id"
        const val EXTRA_SERVER_ID = "extra_server_id"
    }
}
