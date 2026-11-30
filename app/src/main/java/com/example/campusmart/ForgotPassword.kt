package com.example.campusmart

import android.os.Bundle
import android.view.View
import android.widget.EditText
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class ForgotPassword : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.forget_password)

        val email = findViewById<EditText>(R.id.email)

        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.backToLogin).setOnClickListener { finish() }

        findViewById<View>(R.id.btnResetPassword).setOnClickListener {
            val mail = email.text.toString().trim()
            if (!Ui.isValidEmail(mail)) {
                toast("Enter a valid email address")
                return@setOnClickListener
            }

            val user = Repo.findUserByEmail(this, mail)
            if (user == null) {
                toast("No account found for that email")
                return@setOnClickListener
            }

            // Demo flow: instead of sending a real email we issue a temporary
            // password and show it so the account can be recovered.
            val temporary = "Cm" + (100_000..999_999).random()
            Repo.changePassword(this, user.id, temporary)
            toast("Temporary password: $temporary")
            finish()
        }
    }
}
