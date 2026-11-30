package com.example.campusmart.ui

import android.graphics.Color
import android.graphics.Typeface
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import com.example.campusmart.R
import com.example.campusmart.data.ChatThread
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.Listing
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * View helpers shared by the screens. The layouts in this project use static
 * card mockups, so these helpers populate them with real rows from the
 * database instead of requiring a full layout rewrite.
 */
object Ui {

    private const val NAVY = "#12306B"
    private const val GREY = "#888888"

    // -------------------------------------------------------------- listings

    fun bindListingCard(
        card: View?,
        listing: Listing?,
        onClick: ((Listing) -> Unit)? = null
    ) {
        if (card == null) return
        if (listing == null) {
            card.visibility = View.GONE
            card.setOnClickListener(null)
            return
        }

        card.visibility = View.VISIBLE
        val image = imagesIn(card).firstOrNull()
        if (image != null) {
            ImageStore.load(image, listing.coverPath, R.drawable.item_placeholder_png)
        }

        val texts = textsIn(card)
        texts.getOrNull(0)?.text = listing.title
        texts.getOrNull(1)?.text = priceText(listing)
        if (texts.size > 2) {
            texts[2].text = listing.location
        }

        card.setOnClickListener { onClick?.invoke(listing) }
    }

    fun bindSearchResult(
        card: View?,
        chatButton: View?,
        listing: Listing?,
        onCardClick: ((Listing) -> Unit)? = null,
        onChatClick: ((Listing) -> Unit)? = null
    ) {
        if (card == null) return
        if (listing == null) {
            card.visibility = View.GONE
            return
        }

        card.visibility = View.VISIBLE
        val image = imagesIn(card).firstOrNull()
        if (image != null) {
            ImageStore.load(image, listing.coverPath, R.drawable.item_placeholder_png)
        }
        val texts = textsIn(card)
        texts.getOrNull(0)?.text = listing.title
        texts.getOrNull(1)?.text = priceText(listing)

        card.setOnClickListener { onCardClick?.invoke(listing) }
        chatButton?.setOnClickListener { onChatClick?.invoke(listing) }
    }

    fun bindChatCard(
        card: View?,
        thread: ChatThread?,
        onClick: ((ChatThread) -> Unit)? = null
    ) {
        if (card == null) return
        if (thread == null) {
            card.visibility = View.GONE
            card.setOnClickListener(null)
            return
        }

        card.visibility = View.VISIBLE
        imagesIn(card).firstOrNull()?.let {
            ImageStore.load(it, thread.peer.avatarPath, R.drawable.default_pic_png)
        }
        val texts = textsIn(card)
        texts.getOrNull(0)?.text = thread.peer.displayName
        texts.getOrNull(1)?.text = timeAgo(thread.lastTime)
        texts.getOrNull(2)?.text = thread.lastMessage

        card.setOnClickListener { onClick?.invoke(thread) }
    }

    fun loadAvatar(imageView: ImageView?, path: String?) {
        ImageStore.load(imageView ?: return, path, R.drawable.default_pic_png)
    }

    // ---------------------------------------------------------------- prices

    fun money(value: Double): String = "Rs " + String.format(Locale.US, "%,.0f", value)

    fun priceText(listing: Listing): String = when {
        listing.price <= 0.0 && listing.isLend -> "Free to borrow"
        listing.price <= 0.0 -> "Free"
        listing.isLend -> money(listing.price) + " / day"
        else -> money(listing.price)
    }

    // ------------------------------------------------------------------ time

    fun timeAgo(timestamp: Long): String {
        val diff = (System.currentTimeMillis() - timestamp).coerceAtLeast(0)
        return when {
            diff < 60_000 -> "now"
            diff < 3_600_000 -> "${diff / 60_000}m"
            diff < 86_400_000 -> "${diff / 3_600_000}h"
            diff < 2 * 86_400_000 -> "Yesterday"
            diff < 7 * 86_400_000 -> "${diff / 86_400_000}d"
            else -> SimpleDateFormat("dd MMM", Locale.getDefault()).format(Date(timestamp))
        }
    }

    fun clock(timestamp: Long): String =
        SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(timestamp))

    // ------------------------------------------------------------------- tabs

    fun styleTab(tab: View?, active: Boolean) {
        if (tab !is ViewGroup) return
        val label = tab.getChildAt(0) as? TextView ?: return
        label.setTextColor(Color.parseColor(if (active) NAVY else GREY))
        label.setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
        tab.getChildAt(1)?.setBackgroundColor(
            if (active) Color.parseColor(NAVY) else Color.TRANSPARENT
        )
    }

    // -------------------------------------------------------------- utilities

    fun imagesIn(root: View): List<ImageView> {
        val result = mutableListOf<ImageView>()
        collect(root, result, mutableListOf())
        return result
    }

    fun textsIn(root: View): List<TextView> {
        val result = mutableListOf<TextView>()
        collect(root, mutableListOf(), result)
        return result
    }

    private fun collect(
        view: View,
        images: MutableList<ImageView>,
        texts: MutableList<TextView>
    ) {
        when (view) {
            is ImageView -> images.add(view)
            is TextView -> texts.add(view)
        }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                collect(view.getChildAt(index), images, texts)
            }
        }
    }

    fun isValidEmail(value: String): Boolean =
        Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$").matches(value.trim())
}
