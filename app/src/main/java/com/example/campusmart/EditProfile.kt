package com.example.campusmart

import android.os.Bundle
import android.view.View
import android.widget.EditText
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.PhotoPicker
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class EditProfile : BaseActivity() {

    private var avatarPath: String? = null
    private lateinit var photoPicker: PhotoPicker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_edit_profile)
        if (!requireLogin()) return

        val user = currentUser()
        if (user == null) {
            toast("Please sign in again")
            finish()
            return
        }
        avatarPath = user.avatarPath

        val etName = findViewById<EditText>(R.id.etName)
        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etPhone = findViewById<EditText>(R.id.etPhone)
        val etAddress = findViewById<EditText>(R.id.etAddress)

        etName.setText(user.name)
        etEmail.setText(user.email)
        etPhone.setText(user.phone)
        etAddress.setText(user.address)
        ImageStore.load(findViewById(R.id.ivProfile), user.avatarPath, R.drawable.default_pic_png)

        photoPicker = PhotoPicker(this, "Profile photo") { path ->
            avatarPath = path
            ImageStore.load(findViewById(R.id.ivProfile), path, R.drawable.default_pic_png)
        }
        findViewById<View>(R.id.ivCamera).setOnClickListener { photoPicker.showChooser() }
        findViewById<View>(R.id.ivProfile).setOnClickListener { photoPicker.showChooser() }

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }

        findViewById<View>(R.id.btnSaveChanges).setOnClickListener {
            val name = etName.text.toString().trim()
            val email = etEmail.text.toString().trim()
            val phone = etPhone.text.toString().trim()

            when {
                name.length < 2 -> {
                    toast("Enter your full name")
                    return@setOnClickListener
                }
                !Ui.isValidEmail(email) -> {
                    toast("Enter a valid email address")
                    return@setOnClickListener
                }
                phone.isNotEmpty() && phone.count { it.isDigit() } < 7 -> {
                    toast("Enter a valid phone number")
                    return@setOnClickListener
                }
            }

            val updated = user.copy(
                name = name,
                email = email,
                phone = phone,
                address = etAddress.text.toString().trim(),
                avatarPath = avatarPath
            )
            Repo.updateProfile(this, updated)
            toast("Profile updated")
            finish()
        }
    }
}
