package com.example.campusmart.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import androidx.core.content.FileProvider
import com.example.campusmart.CampusMartRepository
import com.squareup.picasso.Picasso
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Handles importing images the user picks from the gallery or captures with the
 * camera. Picked content is copied into app-private storage so it survives
 * after the temporary content URI permission is gone.
 */
object ImageStore {

    private val executor = Executors.newFixedThreadPool(3)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val cache = object : LinkedHashMap<String, Bitmap>(12, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?): Boolean =
            size > MAX_CACHED
    }

    private const val MAX_CACHED = 12
    private const val TARGET_SIZE = 900

    fun imagesDir(context: Context): File =
        File(context.filesDir, "images").apply { if (!exists()) mkdirs() }

    /** Copies a picked content URI into private storage and returns the file path. */
    fun copyFromUri(context: Context, uri: Uri): String? = runCatching {
        val mime = context.contentResolver.getType(uri)
        val extension = when {
            mime?.contains("png", true) == true -> "png"
            mime?.contains("webp", true) == true -> "webp"
            mime?.contains("heic", true) == true -> "heic"
            else -> "jpg"
        }
        val dir = imagesDir(context)
        val file = File(dir, "img_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.$extension")

        val input = context.contentResolver.openInputStream(uri) ?: return null
        input.use { source ->
            FileOutputStream(file).use { target -> source.copyTo(target) }
        }
        if (file.length() == 0L) {
            file.delete()
            return null
        }
        file.absolutePath
    }.getOrNull()

    /** Creates an empty file to receive a camera capture. */
    fun createCaptureFile(context: Context): File =
        File(imagesDir(context), "cap_${System.currentTimeMillis()}.jpg")

    fun uriForFile(context: Context, file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)

    fun load(imageView: ImageView, path: String?, placeholderRes: Int) {
        if (path.isNullOrBlank()) {
            imageView.tag = null
            imageView.setImageResource(placeholderRes)
            return
        }

        // If path is an HTTP URL or a server image filename (not a local /data/... file path)
        if (path.startsWith("http://", true) ||
            path.startsWith("https://", true) ||
            (!path.startsWith("/") && (path.endsWith(".jpg", true) || path.endsWith(".jpeg", true) || path.endsWith(".png", true) || path.endsWith(".webp", true)))
        ) {
            val remoteUrl = if (path.startsWith("http", true)) path else CampusMartRepository.IMAGES_BASE_URL + path
            imageView.tag = remoteUrl
            Picasso.get()
                .load(remoteUrl)
                .placeholder(placeholderRes)
                .error(placeholderRes)
                .into(imageView)
            return
        }

        synchronized(cache) { cache[path] }?.let {
            imageView.tag = path
            imageView.setImageBitmap(it)
            return
        }

        imageView.tag = path
        imageView.setImageResource(placeholderRes)
        executor.execute {
            val bitmap = decodeSampled(path)
            if (bitmap != null) {
                synchronized(cache) { cache[path] = bitmap }
            }
            mainHandler.post {
                if (imageView.tag == path) {
                    if (bitmap != null) imageView.setImageBitmap(bitmap)
                    else imageView.setImageResource(placeholderRes)
                }
            }
        }
    }

    private fun decodeSampled(path: String): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)

        var sample = 1
        while (bounds.outWidth / sample > TARGET_SIZE || bounds.outHeight / sample > TARGET_SIZE) {
            sample *= 2
        }

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = BitmapFactory.decodeFile(path, options) ?: return null

        val rotation = runCatching {
            when (
                ExifInterface(path).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            ) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        }.getOrDefault(0f)

        if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            bitmap = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        }
        bitmap
    }.getOrNull()

    fun delete(path: String?) {
        if (path.isNullOrBlank()) return
        synchronized(cache) { cache.remove(path) }
        runCatching { File(path).delete() }
    }

    /** Encodes a local image file path into a Base64 JPEG string for uploading to AwardSpace PHP API. */
    fun fileToBase64(path: String?, quality: Int = 65): String {
        if (path.isNullOrBlank()) return ""
        if (path.startsWith("http", true) || !path.startsWith("/")) return path
        val bmp = decodeSampled(path) ?: return ""
        return CampusMartRepository.bitmapToBase64(bmp, quality)
    }
}
