package com.example.campusmart

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity
import com.example.campusmart.ui.Ui

class Login : BaseActivity() {

    private var passwordVisible = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.login)

        val email = findViewById<EditText>(R.id.email)
        val password = findViewById<EditText>(R.id.password)
        val toggle = findViewById<ImageView>(R.id.togglePassword)

        toggle.setOnClickListener {
            passwordVisible = !passwordVisible
            val cursor = password.selectionEnd
            password.inputType = if (passwordVisible) {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            } else {
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            password.setSelection(cursor.coerceAtLeast(0))
            toggle.setImageResource(if (passwordVisible) R.drawable.eye else R.drawable.close_eye)
            toggle.setColorFilter(Color.parseColor("#12306B"))
        }

        findViewById<View>(R.id.goToSignup).setOnClickListener {
            startActivity(Intent(this, Signup::class.java))
        }
        findViewById<View>(R.id.forgotPassword).setOnClickListener {
            startActivity(Intent(this, ForgotPassword::class.java))
        }

        findViewById<View>(R.id.btnSignIn).setOnClickListener {
            val mail = email.text.toString().trim()
            val pass = password.text.toString()

            if (!Ui.isValidEmail(mail)) {
                toast("Enter a valid email address")
                return@setOnClickListener
            }
            if (pass.length < 6) {
                toast("Password must be at least 6 characters")
                return@setOnClickListener
            }

            val user = Repo.authenticate(this, mail, pass)
            if (user == null) {
                toast("Incorrect email or password")
                return@setOnClickListener
            }

            if (!user.verified) {
                val code = Repo.newVerificationCode()
                session.startVerification(user.id, user.email, code)
                toast("Demo verification code: $code")
                open(VerifyEmail::class.java)
                return@setOnClickListener
            }

            session.userId = user.id
            if (user.profileComplete) {
                openClear(Home::class.java)
            } else {
                openClear(CreateProfile::class.java)
            }
        }
    }
}
