package com.example.campusmart.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase

/**
 * Single entry point for all data operations. Screens never touch SQLite
 * directly, which keeps the "backend" logic in one place.
 */
object Repo {

    val DEPARTMENTS = listOf(
        "Computer Science",
        "Software Engineering",
        "Electrical Engineering",
        "Mechanical Engineering",
        "Civil Engineering",
        "Business Administration",
        "Economics",
        "Mathematics",
        "Physics",
        "Law",
        "Medicine",
        "Architecture",
        "Mass Communication",
        "Other"
    )

    private const val LISTING_SELECT =
        "SELECT l.*, u.name AS seller_name, u.department AS seller_department, " +
            "u.university AS seller_university, u.avatar_path AS seller_avatar " +
            "FROM listings l JOIN users u ON u.id = l.seller_id "

    // ---------------------------------------------------------------- users

    fun authenticate(context: Context, email: String, password: String): User? {
        val user = findUserByEmail(context, email) ?: return null
        val db = CampusDb.get(context).readableDatabase
        val stored = db.rawQuery(
            "SELECT password_hash FROM users WHERE id = ?",
            arrayOf(user.id.toString())
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        } ?: return null
        return if (stored == CampusDb.sha256(password)) user else null
    }

    fun createUser(context: Context, email: String, password: String): Long? {
        val db = CampusDb.get(context).writableDatabase
        val values = ContentValues().apply {
            put("email", email.trim().lowercase())
            put("password_hash", CampusDb.sha256(password))
            put("created_at", System.currentTimeMillis())
            put("verified", 0)
        }
        val id = db.insertWithOnConflict("users", null, values, SQLiteDatabase.CONFLICT_IGNORE)
        return id.takeIf { it != -1L }
    }

    fun findUserByEmail(context: Context, email: String): User? {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            "SELECT * FROM users WHERE email = ? COLLATE NOCASE LIMIT 1",
            arrayOf(email.trim())
        ).use { cursor -> if (cursor.moveToFirst()) userFrom(cursor) else null }
    }

    fun getUser(context: Context, id: Long): User? {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery("SELECT * FROM users WHERE id = ?", arrayOf(id.toString()))
            .use { cursor -> if (cursor.moveToFirst()) userFrom(cursor) else null }
    }

    fun markVerified(context: Context, userId: Long) {
        val db = CampusDb.get(context).writableDatabase
        db.execSQL("UPDATE users SET verified = 1 WHERE id = ?", arrayOf<Any>(userId))
    }

    fun updateProfile(context: Context, user: User) {
        val db = CampusDb.get(context).writableDatabase
        val values = ContentValues().apply {
            put("name", user.name.trim())
            put("roll_no", user.rollNo.trim())
            put("department", user.department)
            put("university", user.university.trim())
            put("phone", user.phone.trim())
            put("address", user.address.trim())
            put("batch", user.batch.trim())
            put("avatar_path", user.avatarPath)
            put("email", user.email.trim().lowercase())
        }
        runCatching {
            db.update("users", values, "id = ?", arrayOf(user.id.toString()))
        }.onFailure {
            // If the new email is already taken, keep the rest of the profile.
            values.remove("email")
            db.update("users", values, "id = ?", arrayOf(user.id.toString()))
        }
    }

    fun changePassword(context: Context, userId: Long, newPassword: String) {
        val db = CampusDb.get(context).writableDatabase
        db.execSQL(
            "UPDATE users SET password_hash = ? WHERE id = ?",
            arrayOf<Any>(CampusDb.sha256(newPassword), userId)
        )
    }

    fun newVerificationCode(): String = (100_000..999_999).random().toString()

    // ------------------------------------------------------------- listings

    fun createListing(
        context: Context,
        sellerId: Long,
        title: String,
        description: String,
        price: Double,
        mode: String,
        condition: String,
        location: String,
        imagePaths: List<String>,
        category: String = "General"
    ): Long {
        val db = CampusDb.get(context).writableDatabase
        val values = ContentValues().apply {
            put("seller_id", sellerId)
            put("title", title.trim())
            put("description", description.trim())
            put("price", price)
            put("mode", mode)
            put("category", category)
            put("condition", condition)
            put("location", location)
            put("image_paths", imagePaths.joinToString("|"))
            put("created_at", System.currentTimeMillis())
            put("active", 1)
        }
        return db.insert("listings", null, values)
    }

    fun searchListings(
        context: Context,
        query: String? = null,
        mode: String? = null,
        sellerId: Long? = null,
        savedBy: Long? = null,
        limit: Int = 50
    ): List<Listing> {
        val db = CampusDb.get(context).readableDatabase
        val where = StringBuilder(" WHERE l.active = 1")
        val args = mutableListOf<String>()

        if (!mode.isNullOrBlank()) {
            where.append(" AND l.mode = ?")
            args.add(mode)
        }
        if (sellerId != null && sellerId > 0) {
            where.append(" AND l.seller_id = ?")
            args.add(sellerId.toString())
        }
        if (savedBy != null && savedBy > 0) {
            where.append(" AND l.id IN (SELECT listing_id FROM saved_items WHERE user_id = ?)")
            args.add(savedBy.toString())
        }
        if (!query.isNullOrBlank()) {
            where.append(" AND (l.title LIKE ? OR l.description LIKE ? OR l.location LIKE ? OR l.condition LIKE ?)")
            val like = "%${query.trim()}%"
            repeat(4) { args.add(like) }
        }

        val sql = LISTING_SELECT + where + " ORDER BY l.created_at DESC LIMIT ?"
        args.add(limit.coerceAtLeast(1).toString())

        return db.rawQuery(sql, args.toTypedArray()).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(listingFrom(cursor))
            }
        }
    }

    fun getListing(context: Context, id: Long): Listing? {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            LISTING_SELECT + " WHERE l.id = ? LIMIT 1",
            arrayOf(id.toString())
        ).use { cursor -> if (cursor.moveToFirst()) listingFrom(cursor) else null }
    }

    fun toggleSaved(context: Context, userId: Long, listingId: Long): Boolean {
        val db = CampusDb.get(context).writableDatabase
        val saved = isSaved(context, userId, listingId)
        if (saved) {
            db.delete("saved_items", "user_id = ? AND listing_id = ?", arrayOf(userId.toString(), listingId.toString()))
        } else {
            val values = ContentValues().apply {
                put("user_id", userId)
                put("listing_id", listingId)
                put("created_at", System.currentTimeMillis())
            }
            db.insertWithOnConflict("saved_items", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
        return !saved
    }

    fun isSaved(context: Context, userId: Long, listingId: Long): Boolean {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            "SELECT 1 FROM saved_items WHERE user_id = ? AND listing_id = ?",
            arrayOf(userId.toString(), listingId.toString())
        ).use { it.moveToFirst() }
    }

    // ----------------------------------------------------------------- chats

    fun getOrCreateChat(context: Context, me: Long, peer: Long, listingId: Long?): Long {
        val db = CampusDb.get(context).writableDatabase
        val pairArgs = arrayOf(me.toString(), peer.toString(), peer.toString(), me.toString())
        val cursor = if (listingId == null) {
            db.rawQuery(
                "SELECT id FROM chats WHERE ((user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?)) " +
                    "AND listing_id IS NULL ORDER BY id LIMIT 1",
                pairArgs
            )
        } else {
            db.rawQuery(
                "SELECT id FROM chats WHERE ((user_a = ? AND user_b = ?) OR (user_a = ? AND user_b = ?)) " +
                    "AND listing_id = ? ORDER BY id LIMIT 1",
                pairArgs + listingId.toString()
            )
        }
        cursor.use { if (it.moveToFirst()) return it.getLong(0) }

        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("user_a", me)
            put("user_b", peer)
            put("listing_id", listingId)
            put("created_at", now)
            put("updated_at", now)
        }
        return db.insert("chats", null, values)
    }

    fun getChatThreads(context: Context, userId: Long): List<ChatThread> {
        val db = CampusDb.get(context).readableDatabase
        val threads = mutableListOf<ChatThread>()
        db.rawQuery(
            "SELECT * FROM chats WHERE user_a = ? OR user_b = ? ORDER BY updated_at DESC",
            arrayOf(userId.toString(), userId.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                val chatId = cursor.getLong(cursor.getColumnIndexOrThrow("id"))
                val userA = cursor.getLong(cursor.getColumnIndexOrThrow("user_a"))
                val userB = cursor.getLong(cursor.getColumnIndexOrThrow("user_b"))
                val listingId = cursor.getLong(cursor.getColumnIndexOrThrow("listing_id"))
                    .takeIf { !cursor.isNull(cursor.getColumnIndexOrThrow("listing_id")) }
                val peerId = if (userA == userId) userB else userA
                val peer = getUser(context, peerId) ?: continue

                val last = db.rawQuery(
                    "SELECT text, image_path, created_at FROM messages WHERE chat_id = ? " +
                        "ORDER BY created_at DESC, id DESC LIMIT 1",
                    arrayOf(chatId.toString())
                ).use { m ->
                    if (m.moveToFirst()) {
                        val text = m.getString(0).orEmpty()
                        val image = m.getString(1)
                        val time = m.getLong(2)
                        val preview = if (text.isNotBlank()) text else "📷 Photo"
                        Triple(preview, time, image)
                    } else {
                        null
                    }
                }

                threads.add(
                    ChatThread(
                        id = chatId,
                        peer = peer,
                        lastMessage = last?.first ?: "Start the conversation",
                        lastTime = last?.second ?: cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                        listingId = listingId
                    )
                )
            }
        }
        return threads
    }

    fun getMessages(context: Context, chatId: Long): List<Message> {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            "SELECT * FROM messages WHERE chat_id = ? ORDER BY created_at ASC, id ASC",
            arrayOf(chatId.toString())
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        Message(
                            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
                            chatId = cursor.getLong(cursor.getColumnIndexOrThrow("chat_id")),
                            senderId = cursor.getLong(cursor.getColumnIndexOrThrow("sender_id")),
                            text = cursor.getString(cursor.getColumnIndexOrThrow("text")).orEmpty(),
                            imagePath = cursor.getString(cursor.getColumnIndexOrThrow("image_path")),
                            createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
                        )
                    )
                }
            }
        }
    }

    fun sendMessage(
        context: Context,
        chatId: Long,
        senderId: Long,
        text: String,
        imagePath: String? = null
    ): Long {
        val db = CampusDb.get(context).writableDatabase
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("chat_id", chatId)
            put("sender_id", senderId)
            put("text", text.trim())
            put("image_path", imagePath)
            put("created_at", now)
            put("read", 0)
        }
        val id = db.insert("messages", null, values)
        db.execSQL("UPDATE chats SET updated_at = ? WHERE id = ?", arrayOf<Any>(now, chatId))
        return id
    }

    /**
     * Creates a few friendly threads so the Chats tab is never empty for a
     * newly registered student. Runs at most once per account.
     */
    fun ensureDemoChats(context: Context, userId: Long) {
        val db = CampusDb.get(context).writableDatabase
        val exists = db.rawQuery(
            "SELECT COUNT(*) FROM chats WHERE user_a = ? OR user_b = ?",
            arrayOf(userId.toString(), userId.toString())
        ).use { it.moveToFirst() && it.getLong(0) > 0L }
        if (exists) return

        val starters = listOf(
            "sara@campus.edu" to ("Hi! Is the Calculus book still available?" to "Yes, it is. 9th edition, good condition."),
            "ali@campus.edu" to ("I can lend the calculator till Friday" to "That works for me, thanks!"),
            "hamza@campus.edu" to ("Okay, meet at the cafeteria" to "Perfect, see you at 3."),
            "ayesha@campus.edu" to ("Can you do Rs 250?" to "Yes, Rs 250 is fine.")
        )

        val now = System.currentTimeMillis()
        starters.forEachIndexed { index, (email, texts) ->
            val peer = findUserByEmail(context, email) ?: return@forEachIndexed
            if (peer.id == userId) return@forEachIndexed

            val chatId = getOrCreateChat(context, userId, peer.id, null)
            val base = now - (index + 1) * 3_600_000L
            insertMessage(db, chatId, peer.id, texts.first, base)
            insertMessage(db, chatId, userId, texts.second, base + 120_000L)
            db.execSQL(
                "UPDATE chats SET updated_at = ? WHERE id = ?",
                arrayOf<Any>(base + 120_000L, chatId)
            )
        }
    }

    private fun insertMessage(db: SQLiteDatabase, chatId: Long, senderId: Long, text: String, at: Long) {
        val values = ContentValues().apply {
            put("chat_id", chatId)
            put("sender_id", senderId)
            put("text", text)
            put("created_at", at)
            put("read", 1)
        }
        db.insert("messages", null, values)
    }

    // --------------------------------------------------------------- mapping

    private fun userFrom(cursor: Cursor): User = User(
        id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
        email = cursor.getString(cursor.getColumnIndexOrThrow("email")).orEmpty(),
        name = cursor.getString(cursor.getColumnIndexOrThrow("name")).orEmpty(),
        rollNo = cursor.getString(cursor.getColumnIndexOrThrow("roll_no")).orEmpty(),
        department = cursor.getString(cursor.getColumnIndexOrThrow("department")).orEmpty(),
        university = cursor.getString(cursor.getColumnIndexOrThrow("university")).orEmpty(),
        phone = cursor.getString(cursor.getColumnIndexOrThrow("phone")).orEmpty(),
        address = cursor.getString(cursor.getColumnIndexOrThrow("address")).orEmpty(),
        batch = cursor.getString(cursor.getColumnIndexOrThrow("batch")).orEmpty(),
        avatarPath = cursor.getString(cursor.getColumnIndexOrThrow("avatar_path")),
        verified = cursor.getInt(cursor.getColumnIndexOrThrow("verified")) == 1
    )

    private fun listingFrom(cursor: Cursor): Listing {
        val images = cursor.getString(cursor.getColumnIndexOrThrow("image_paths"))
            .orEmpty()
            .split("|")
            .filter { it.isNotBlank() }

        return Listing(
            id = cursor.getLong(cursor.getColumnIndexOrThrow("id")),
            sellerId = cursor.getLong(cursor.getColumnIndexOrThrow("seller_id")),
            sellerName = cursor.getString(cursor.getColumnIndexOrThrow("seller_name")).orEmpty(),
            sellerDepartment = cursor.getString(cursor.getColumnIndexOrThrow("seller_department")).orEmpty(),
            sellerUniversity = cursor.getString(cursor.getColumnIndexOrThrow("seller_university")).orEmpty(),
            sellerAvatar = cursor.getString(cursor.getColumnIndexOrThrow("seller_avatar")),
            title = cursor.getString(cursor.getColumnIndexOrThrow("title")).orEmpty(),
            description = cursor.getString(cursor.getColumnIndexOrThrow("description")).orEmpty(),
            price = cursor.getDouble(cursor.getColumnIndexOrThrow("price")),
            mode = cursor.getString(cursor.getColumnIndexOrThrow("mode")).orEmpty(),
            condition = cursor.getString(cursor.getColumnIndexOrThrow("condition")).orEmpty(),
            location = cursor.getString(cursor.getColumnIndexOrThrow("location")).orEmpty(),
            imagePaths = images,
            createdAt = cursor.getLong(cursor.getColumnIndexOrThrow("created_at"))
        )
    }
}
