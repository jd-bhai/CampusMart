package com.example.campusmart

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.Listing
import com.example.campusmart.data.PhotoPicker
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class ListItem : BaseActivity() {

    private var sellSelected = true
    private val photos = mutableListOf<String>()
    private lateinit var photoPicker: PhotoPicker

    private val pickMany = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(MAX_PHOTOS)
    ) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val room = MAX_PHOTOS - photos.size
        if (room <= 0) {
            toast("You can add up to $MAX_PHOTOS photos")
            return@registerForActivityResult
        }
        uris.take(room).forEach { uri ->
            ImageStore.copyFromUri(this, uri)?.let { photos.add(it) }
        }
        if (uris.size > room) toast("You can add up to $MAX_PHOTOS photos")
        refreshPhotoCard()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_list_item)
        if (!requireLogin()) return

        photoPicker = PhotoPicker(this, "Add a photo") { path ->
            if (photos.size < MAX_PHOTOS) {
                photos.add(path)
                refreshPhotoCard()
            } else {
                ImageStore.delete(path)
                toast("You can add up to $MAX_PHOTOS photos")
            }
        }

        sellSelected = intent.getStringExtra(EXTRA_MODE) != Listing.MODE_LEND

        val tvSell = findViewById<TextView>(R.id.tvSell)
        val tvLend = findViewById<TextView>(R.id.tvLend)

        tvSell.setOnClickListener {
            sellSelected = true
            updateToggle(tvSell, tvLend)
        }
        tvLend.setOnClickListener {
            sellSelected = false
            updateToggle(tvSell, tvLend)
        }
        updateToggle(tvSell, tvLend)

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }
        findViewById<View>(R.id.cardAddPhotos).setOnClickListener { showPhotoOptions() }
        findViewById<View>(R.id.btnPostItem).setOnClickListener { postItem() }

        refreshPhotoCard()
    }

    private fun showPhotoOptions() {
        AlertDialog.Builder(this)
            .setTitle("Add photos")
            .setItems(arrayOf("Choose from gallery", "Take a photo")) { _, which ->
                when (which) {
                    0 -> {
                        if (photos.size >= MAX_PHOTOS) toast("You can add up to $MAX_PHOTOS photos")
                        else pickMany.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    }
                    1 -> {
                        if (photos.size >= MAX_PHOTOS) toast("You can add up to $MAX_PHOTOS photos")
                        else photoPicker.takePhoto()
                    }
                }
            }
            .show()
    }

    private fun refreshPhotoCard() {
        val card = findViewById<View>(R.id.cardAddPhotos)
        val image = Ui.imagesIn(card).firstOrNull()
        if (image != null) {
            val size = if (photos.isEmpty()) 40 else 84
            image.layoutParams = image.layoutParams.apply {
                width = dp(size)
                height = dp(size)
            }
            image.scaleType = if (photos.isEmpty()) {
                ImageView.ScaleType.FIT_CENTER
            } else {
                ImageView.ScaleType.CENTER_CROP
            }
            ImageStore.load(
                image,
                photos.firstOrNull(),
                R.drawable.add_picture_png
            )
        }

        val texts = Ui.textsIn(card)
        texts.getOrNull(0)?.text =
            if (photos.isEmpty()) "Add photos" else "${photos.size} of $MAX_PHOTOS selected"
        texts.getOrNull(1)?.text =
            if (photos.isEmpty()) "Up to $MAX_PHOTOS photos" else "Tap to add more"
    }

    private fun postItem() {
        val title = findViewById<EditText>(R.id.etItemTitle).text.toString().trim()
        val priceText = findViewById<EditText>(R.id.etPrice).text.toString().trim()
        val description = findViewById<EditText>(R.id.etDescription).text.toString().trim()
        val condition = findViewById<Spinner>(R.id.spCondition).selectedItem?.toString() ?: "Good"

        val price = if (priceText.isEmpty()) 0.0 else priceText.toDoubleOrNull()

        when {
            title.length < 3 -> {
                toast("Give your item a clear title")
                return
            }
            price == null || price < 0 -> {
                toast("Enter a valid price (use 0 for free)")
                return
            }
            description.length < 5 -> {
                toast("Add a short description")
                return
            }
        }

        val user = currentUser()
        val location = user?.university?.takeIf { it.isNotBlank() }
            ?.let { "$it • Main Campus" } ?: "Main Campus"

        val listingId = Repo.createListing(
            context = this,
            sellerId = session.userId,
            title = title,
            description = description,
            price = price ?: 0.0,
            mode = if (sellSelected) Listing.MODE_SELL else Listing.MODE_LEND,
            condition = condition,
            location = location,
            imagePaths = photos
        )

        toast("Your item is live")
        startActivity(
            Intent(this, ItemDetails::class.java)
                .putExtra(ItemDetails.EXTRA_ID, listingId)
        )
        finish()
    }

    private fun updateToggle(tvSell: TextView, tvLend: TextView) {
        tvSell.setBackgroundResource(if (sellSelected) R.drawable.bg_toggle_selected else 0)
        tvLend.setBackgroundResource(if (!sellSelected) R.drawable.bg_toggle_selected else 0)
        tvSell.setTextColor(if (sellSelected) Color.WHITE else Color.parseColor("#555555"))
        tvLend.setTextColor(if (!sellSelected) Color.WHITE else Color.parseColor("#555555"))
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_MODE = "extra_mode"
        private const val MAX_PHOTOS = 5
    }
}
