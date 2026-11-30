package com.example.campusmart

import android.os.Bundle
import android.view.View
import android.widget.EditText
import com.example.campusmart.data.Repo
import com.example.campusmart.ui.BaseActivity

class VerifyEmail : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setScreenLayout(R.layout.verify_email)

        val codeField = findViewById<EditText>(R.id.verificationCode)

        if (session.pendingUserId <= 0L) {
            toast("Please sign in again")
            finish()
            return
        }

        session.pendingCode?.let { toast("Demo verification code: $it") }

        findViewById<View>(R.id.back).setOnClickListener { finish() }

        findViewById<View>(R.id.resendCode).setOnClickListener {
            val code = Repo.newVerificationCode()
            session.pendingCode = code
            toast("New demo verification code: $code")
        }

        findViewById<View>(R.id.btnVerify).setOnClickListener {
            val entered = codeField.text.toString().trim()
            val expected = session.pendingCode

            if (entered.isEmpty()) {
                toast("Enter the verification code")
                return@setOnClickListener
            }
            if (expected == null || entered != expected) {
                toast("That code is not correct")
                return@setOnClickListener
            }

            val userId = session.pendingUserId
            Repo.markVerified(this, userId)
            session.clearVerification()
            session.userId = userId

            val user = Repo.getUser(this, userId)
            if (user != null && user.profileComplete) {
                openClear(Home::class.java)
            } else {
                openClear(CreateProfile::class.java)
            }
        }
    }
}
