package com.example.campusmart.data

import android.content.Context
import org.json.JSONArray

/**
 * Small persistent store for the active session, the in-progress signup
 * verification and the recent search terms.
 */
class Session(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("campusmart_session", Context.MODE_PRIVATE)

    var userId: Long
        get() = prefs.getLong(KEY_USER_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_USER_ID, value).apply()

    /** Account that is signed up but not verified yet. */
    var pendingUserId: Long
        get() = prefs.getLong(KEY_PENDING_USER, 0L)
        set(value) = prefs.edit().putLong(KEY_PENDING_USER, value).apply()

    var pendingCode: String?
        get() = prefs.getString(KEY_PENDING_CODE, null)
        set(value) = prefs.edit().putString(KEY_PENDING_CODE, value).apply()

    var pendingEmail: String?
        get() = prefs.getString(KEY_PENDING_EMAIL, null)
        set(value) = prefs.edit().putString(KEY_PENDING_EMAIL, value).apply()

    val isLoggedIn: Boolean get() = userId > 0L

    fun clear() = prefs.edit().clear().apply()

    fun signOut() {
        prefs.edit()
            .remove(KEY_USER_ID)
            .apply()
    }

    fun startVerification(userId: Long, email: String, code: String) {
        prefs.edit()
            .putLong(KEY_PENDING_USER, userId)
            .putString(KEY_PENDING_EMAIL, email)
            .putString(KEY_PENDING_CODE, code)
            .apply()
    }

    fun clearVerification() {
        prefs.edit()
            .remove(KEY_PENDING_USER)
            .remove(KEY_PENDING_EMAIL)
            .remove(KEY_PENDING_CODE)
            .apply()
    }

    var recentSearches: List<String>
        get() {
            val raw = prefs.getString(KEY_RECENT_SEARCHES, null) ?: return emptyList()
            return runCatching {
                val array = JSONArray(raw)
                (0 until array.length()).map { array.getString(it) }
            }.getOrDefault(emptyList())
        }
        set(value) {
            val array = JSONArray()
            value.map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(MAX_RECENT)
                .forEach { array.put(it) }
            prefs.edit().putString(KEY_RECENT_SEARCHES, array.toString()).apply()
        }

    fun addRecentSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        recentSearches = listOf(trimmed) + recentSearches.filterNot { it.equals(trimmed, true) }
    }

    private companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_PENDING_USER = "pending_user_id"
        const val KEY_PENDING_CODE = "pending_code"
        const val KEY_PENDING_EMAIL = "pending_email"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val MAX_RECENT = 5
    }
}
