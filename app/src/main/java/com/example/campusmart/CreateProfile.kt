package com.example.campusmart

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import com.example.campusmart.data.ImageStore
import com.example.campusmart.data.PhotoPicker
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity

class CreateProfile : BaseActivity() {

    private var avatarPath: String? = null
    private lateinit var photoPicker: PhotoPicker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.activity_create_profile)
        if (!requireLogin()) return

        val existing = currentUser()
        avatarPath = existing?.avatarPath

        val etName = findViewById<EditText>(R.id.etName)
        val etRollNo = findViewById<EditText>(R.id.etRollNo)
        val etUniversity = findViewById<EditText>(R.id.etUniversity)
        val etEmail = findViewById<EditText>(R.id.etEmail)
        val etPhone = findViewById<EditText>(R.id.etPhone)
        val etAddress = findViewById<EditText>(R.id.etAddress)
        val spDepartment = findViewById<Spinner>(R.id.spDepartment)

        val adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            Repo.DEPARTMENTS
        )
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spDepartment.adapter = adapter

        existing?.let {
            etName.setText(it.name)
            etRollNo.setText(it.rollNo)
            etUniversity.setText(it.university.ifBlank { "FAST NUCES Lahore" })
            etEmail.setText(it.email)
            etPhone.setText(it.phone)
            etAddress.setText(it.address)
            val index = Repo.DEPARTMENTS.indexOf(it.department)
            if (index >= 0) spDepartment.setSelection(index, false)
            ImageStore.load(findViewById(R.id.ivProfile), it.avatarPath, R.drawable.default_pic_png)
        }

        photoPicker = PhotoPicker(this, "Profile photo") { path ->
            avatarPath = path
            ImageStore.load(findViewById(R.id.ivProfile), path, R.drawable.default_pic_png)
        }
        findViewById<View>(R.id.ivCamera).setOnClickListener { photoPicker.showChooser() }
        findViewById<View>(R.id.ivProfile).setOnClickListener { photoPicker.showChooser() }

        findViewById<View>(R.id.ivBack).setOnClickListener { finish() }

        findViewById<View>(R.id.btnSave).setOnClickListener {
            val name = etName.text.toString().trim()
            val rollNo = etRollNo.text.toString().trim()
            val university = etUniversity.text.toString().trim()
            val department = spDepartment.selectedItem?.toString().orEmpty()

            when {
                name.length < 2 -> {
                    toast("Enter your full name")
                    return@setOnClickListener
                }
                rollNo.isEmpty() -> {
                    toast("Enter your roll number")
                    return@setOnClickListener
                }
                university.isEmpty() -> {
                    toast("Enter your university")
                    return@setOnClickListener
                }
            }

            val user = existing ?: return@setOnClickListener
            val updated = user.copy(
                name = name,
                rollNo = rollNo,
                department = department,
                university = university,
                phone = etPhone.text.toString().trim(),
                address = etAddress.text.toString().trim(),
                batch = user.batch.ifBlank { batchFromRoll(rollNo) },
                avatarPath = avatarPath
            )
            Repo.updateProfile(this, updated)
            toast("Profile saved")
            openClear(Home::class.java)
        }
    }

    private fun batchFromRoll(rollNo: String): String {
        val match = Regex("^(\\d{2})").find(rollNo) ?: return "CampusMart student"
        return "20" + match.groupValues[1]
    }
}
