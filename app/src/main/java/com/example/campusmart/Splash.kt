package com.example.campusmart

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session

/**
 * Entry point. Routes to the right starting screen based on the saved session
 * and whether the student has completed their profile.
 */
class Splash : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.splash)

        window.decorView.postDelayed({ route() }, 850)
    }

    private fun route() {
        if (isFinishing || isDestroyed) return

        val session = Session(this)
        val target: Class<*> = when {
            !session.isLoggedIn -> Login::class.java
            else -> {
                val user = Repo.getUser(this, session.userId)
                when {
                    user == null -> {
                        session.signOut()
                        Login::class.java
                    }
                    !user.profileComplete -> CreateProfile::class.java
                    else -> Home::class.java
                }
            }
        }

        startActivity(
            Intent(this, target)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
        finish()
    }
}
