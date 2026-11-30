package com.example.campusmart.data

import android.app.AlertDialog
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File

/**
 * Reusable "change photo" helper that gives the user the choice between the
 * system photo picker and the device camera, then hands back a private file
 * path ready to be stored in the database.
 *
 * Must be created inside `onCreate` (before the activity is STARTED).
 */
class PhotoPicker(
    private val activity: ComponentActivity,
    private val title: String = "Add photo",
    private val onPicked: (String) -> Unit
) {
    private var pendingFile: File? = null

    private val gallery = activity.registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        val path = ImageStore.copyFromUri(activity, uri)
        if (path != null) {
            onPicked(path)
        } else {
            toast("Could not read the selected image")
        }
    }

    private val camera = activity.registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val file = pendingFile
        pendingFile = null
        if (success && file != null && file.exists() && file.length() > 0) {
            onPicked(file.absolutePath)
        } else {
            file?.delete()
            if (success) toast("The photo was not saved")
        }
    }

    fun showChooser() {
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setItems(arrayOf("Choose from gallery", "Take a photo")) { _, which ->
                when (which) {
                    0 -> pickFromGallery()
                    1 -> takePhoto()
                }
            }
            .show()
    }

    fun pickFromGallery() {
        gallery.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    fun takePhoto() {
        val file = ImageStore.createCaptureFile(activity)
        pendingFile = file
        try {
            camera.launch(ImageStore.uriForFile(activity, file))
        } catch (e: Exception) {
            file.delete()
            pendingFile = null
            toast("No camera app is available on this device")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_SHORT).show()
    }
}
