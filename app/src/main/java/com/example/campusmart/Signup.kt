package com.example.campusmart

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Signup : BaseActivity() {

    private var passwordVisible = false
    private var confirmVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.signup)

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val confirm = findViewById<EditText>(R.id.confirmPassword)

        findViewById<View>(R.id.back).setOnClickListener { finish() }
        findViewById<View>(R.id.goToLogin).setOnClickListener { finish() }

        findViewById<ImageView>(R.id.togglePassword).setOnClickListener { view ->
            passwordVisible = !passwordVisible
            toggle(password, view as ImageView, passwordVisible)
        }
        findViewById<ImageView>(R.id.toggleConfirmPassword).setOnClickListener { view ->
            confirmVisible = !confirmVisible
            toggle(confirm, view as ImageView, confirmVisible)
        }

        findViewById<View>(R.id.btnCreateAccount).setOnClickListener {
            val mail = email.text.toString().trim()
            val pass = password.text.toString()
            val again = confirm.text.toString()

            if (!Ui.isValidEmail(mail)) {
                toast("Enter a valid email address")
                return@setOnClickListener
            }
            if (pass.length < 6) {
                toast("Password must be at least 6 characters")
                return@setOnClickListener
            }
            if (pass != again) {
                toast("Passwords do not match")
                return@setOnClickListener
            }

            val userId = Repo.createUser(this, mail, pass)
            if (userId == null) {
                toast("This email is already registered. Try signing in.")
                return@setOnClickListener
            }

            val code = Repo.newVerificationCode()
            session.startVerification(userId, mail, code)
            toast("Demo verification code: $code")
            open(VerifyEmail::class.java)
        }
    }

    private fun toggle(field: EditText, icon: ImageView, visible: Boolean) {
        val cursor = field.selectionEnd
        field.inputType = if (visible) {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        field.setSelection(cursor.coerceAtLeast(0))
        icon.setImageResource(if (visible) R.drawable.eye else R.drawable.close_eye)
        icon.setColorFilter(Color.parseColor("#12306B"))
    }
}
