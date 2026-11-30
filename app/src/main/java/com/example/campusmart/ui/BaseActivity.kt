package com.example.campusmart.ui

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.example.campusmart.Chats
import com.example.campusmart.Home
import com.example.campusmart.ListItem
import com.example.campusmart.Login
import com.example.campusmart.Marketplace
import com.example.campusmart.MyProfile
import com.example.campusmart.R
import com.example.campusmart.data.Repo
import com.example.campusmart.data.Session
import com.example.campusmart.data.User

/**
 * Shared plumbing for every screen: edge-to-edge insets, session access,
 * bottom navigation and a login guard.
 */
abstract class BaseActivity : AppCompatActivity() {

    protected lateinit var session: Session

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        session = Session(this)
        enableEdgeToEdge()
    }

    protected fun setScreenLayout(layoutRes: Int) {
        setContentView(layoutRes)
        findViewById<View?>(R.id.main)?.let { applyInsets(it) }
    }

    protected fun applyInsets(root: View) {
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            // With edge-to-edge enabled the window no longer resizes for the
            // keyboard, so keep the content (e.g. the chat input bar) above it
            // by padding the root with the taller of the nav bar / IME insets.
            val bottom = maxOf(bars.bottom, ime.bottom)
            view.setPadding(bars.left, bars.top, bars.right, bottom)
            onInsetsApplied(insets, bottom)
            insets
        }
    }

    /** Called whenever updated window insets are applied to [R.id.main]. */
    protected open fun onInsetsApplied(insets: WindowInsetsCompat, bottomInset: Int) = Unit

    /** Pushes [cls] while keeping a single instance of each screen. */
    protected fun open(cls: Class<*>) {
        open(cls, {})
    }

    protected fun open(cls: Class<*>, configure: (Intent) -> Unit) {
        if (cls == this::class.java) return
        val intent = Intent(this, cls)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        configure(intent)
        startActivity(intent)
    }

    /** Opens [cls] as a brand new root task (used after login / logout). */
    protected fun openClear(cls: Class<*>, configure: (Intent) -> Unit = {}) {
        val intent = Intent(this, cls)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        configure(intent)
        startActivity(intent)
        finish()
    }

    protected fun wireBottomNav() {
        findViewById<View?>(R.id.navHome)?.setOnClickListener { open(Home::class.java) }
        findViewById<View?>(R.id.navMarket)?.setOnClickListener { open(Marketplace::class.java) }
        findViewById<View?>(R.id.navSell)?.setOnClickListener { open(ListItem::class.java) }
        findViewById<View?>(R.id.navChat)?.setOnClickListener { open(Chats::class.java) }
        findViewById<View?>(R.id.navProfile)?.setOnClickListener { open(MyProfile::class.java) }
    }

    /** Returns current user or null; redirects to login when signed out. */
    protected fun requireLogin(): Boolean {
        if (session.isLoggedIn) return true
        openClear(Login::class.java)
        return false
    }

    protected fun currentUser(): User? = Repo.getUser(this, session.userId)

    protected fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
