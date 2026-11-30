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

    var lastNotifiedMsgTime: Long
        get() = prefs.getLong(KEY_LAST_MSG_TIME, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_MSG_TIME, value).apply()

    var lastNotifiedItemTime: Long
        get() = prefs.getLong(KEY_LAST_ITEM_TIME, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_ITEM_TIME, value).apply()

    var lastSeenMaxItemId: Int
        get() = prefs.getInt(KEY_LAST_ITEM_ID, 0)
        set(value) = prefs.edit().putInt(KEY_LAST_ITEM_ID, value).apply()

    fun hasNotifiedKey(key: String): Boolean {
        val set = prefs.getStringSet(KEY_NOTIFIED_KEYS, emptySet()) ?: emptySet()
        return set.contains(key)
    }

    fun markNotifiedKey(key: String) {
        val existing = (prefs.getStringSet(KEY_NOTIFIED_KEYS, emptySet()) ?: emptySet()).toMutableList()
        if (existing.contains(key)) return
        existing.add(key)
        // Keep last 200 keys bounded
        val trimmed = if (existing.size > 200) existing.takeLast(200) else existing
        prefs.edit().putStringSet(KEY_NOTIFIED_KEYS, trimmed.toSet()).apply()
    }

    private companion object {
        const val KEY_USER_ID = "user_id"
        const val KEY_PENDING_USER = "pending_user_id"
        const val KEY_PENDING_CODE = "pending_code"
        const val KEY_PENDING_EMAIL = "pending_email"
        const val KEY_RECENT_SEARCHES = "recent_searches"
        const val KEY_LAST_MSG_TIME = "last_notified_msg_time"
        const val KEY_LAST_ITEM_TIME = "last_notified_item_time"
        const val KEY_LAST_ITEM_ID = "last_seen_max_item_id"
        const val KEY_NOTIFIED_KEYS = "notified_keys"
        const val MAX_RECENT = 5
    }
}
