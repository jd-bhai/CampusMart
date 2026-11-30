package com.example.campusmart.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import com.example.campusmart.CampusMartRepository
import com.example.campusmart.FirebaseChatManager
import com.example.campusmart.ItemModel
import com.example.campusmart.NotificationHelper
import com.example.campusmart.UserModel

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
            put("is_synced", 0)
        }
        runCatching {
            db.update("users", values, "id = ?", arrayOf(user.id.toString()))
        }.onFailure {
            // If the new email is already taken, keep the rest of the profile.
            values.remove("email")
            db.update("users", values, "id = ?", arrayOf(user.id.toString()))
        }

        // Also sync profile to live AwardSpace MySQL database (or queue for offline sync)
        pushUserToCloud(context, user)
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
            put("server_id", 0)
            put("is_synced", 0)
        }
        val localId = db.insert("listings", null, values)

        // Immediately upload to live AwardSpace PHP + MySQL if online (or keep is_synced=0 for auto-sync when online)
        pushListingToCloud(context, localId)
        return localId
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

    fun getListingByServerId(context: Context, serverId: Int): Listing? {
        if (serverId <= 0) return null
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            LISTING_SELECT + " WHERE l.server_id = ? LIMIT 1",
            arrayOf(serverId.toString())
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
                        lastMessage = last?.first ?: "Tap to start chatting 👋",
                        lastTime = last?.second ?: cursor.getLong(cursor.getColumnIndexOrThrow("updated_at")),
                        listingId = listingId
                    )
                )
            }
        }
        // Show real registered classmates (non-seed @campus.edu accounts) at the very top of Chats!
        return threads
            .distinctBy { it.peer.id }
            .sortedWith(
                compareByDescending<ChatThread> { !it.peer.email.endsWith("@campus.edu", ignoreCase = true) }
                    .thenByDescending { it.lastTime }
            )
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
        val now = FirebaseChatManager.serverTimeNow()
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

        // Find the peer user for this chat and transmit across devices via Firebase & Cloud API
        val peerId = db.rawQuery(
            "SELECT user_a, user_b FROM chats WHERE id = ? LIMIT 1",
            arrayOf(chatId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                val a = c.getLong(0)
                val b = c.getLong(1)
                if (a == senderId) b else a
            } else 0L
        }
        val sender = getUser(context, senderId)
        val receiver = if (peerId > 0L) getUser(context, peerId) else null
        if (sender != null && receiver != null) {
            FirebaseChatManager.sendCrossDeviceMessage(
                context = context,
                sender = sender,
                receiver = receiver,
                text = text.trim(),
                localImagePath = imagePath,
                createdAt = now
            )
        }

        return id
    }

    /**
     * Merges a message received from Firebase Realtime Database or Cloud PHP API into
     * local SQLite (`users`, `chats`, and `messages`) so both Chats and ChatDetail update live.
     * Returns true if a new message row was inserted.
     */
    fun mergeRemoteChatMessage(
        context: Context,
        senderEmail: String,
        senderName: String,
        receiverEmail: String,
        receiverName: String,
        text: String,
        image: String,
        createdAt: Long
    ): Boolean {
        val sEmail = senderEmail.trim().lowercase()
        val rEmail = receiverEmail.trim().lowercase()
        if (sEmail.isBlank() || rEmail.isBlank()) return false

        val db = CampusDb.get(context).writableDatabase
        val senderLocalId = ensureUserByEmail(db, sEmail, senderName)
        val receiverLocalId = ensureUserByEmail(db, rEmail, receiverName)
        val chatId = getOrCreateChat(context, senderLocalId, receiverLocalId, null)

        // Avoid inserting duplicate messages (within 2 seconds with same sender and text)
        val exists = db.rawQuery(
            "SELECT 1 FROM messages WHERE chat_id = ? AND sender_id = ? AND text = ? AND ABS(created_at - ?) <= 2000 LIMIT 1",
            arrayOf(chatId.toString(), senderLocalId.toString(), text.trim(), createdAt.toString())
        ).use { it.moveToFirst() }

        if (exists) return false

        val cv = ContentValues().apply {
            put("chat_id", chatId)
            put("sender_id", senderLocalId)
            put("text", text.trim())
            put("image_path", image.takeIf { it.isNotBlank() })
            put("created_at", createdAt)
            put("read", 1)
        }
        db.insert("messages", null, cv)
        db.execSQL(
            "UPDATE chats SET updated_at = MAX(updated_at, ?) WHERE id = ?",
            arrayOf<Any>(createdAt, chatId)
        )
        return true
    }

    fun ensureUserByEmail(
        db: SQLiteDatabase,
        email: String,
        name: String = "",
        rollNo: String = "",
        department: String = "",
        university: String = "",
        phone: String = "",
        address: String = "",
        dp: String = ""
    ): Long {
        val cleanEmail = email.trim().lowercase()
        db.rawQuery(
            "SELECT id, avatar_path, name, roll_no, department, university FROM users WHERE LOWER(email) = ? LIMIT 1",
            arrayOf(cleanEmail)
        ).use { c ->
            if (c.moveToFirst()) {
                val existingId = c.getLong(0)
                val existingAvatar = c.getString(1).orEmpty()
                val existingName = c.getString(2).orEmpty()
                val cv = ContentValues()
                if (name.isNotBlank() && existingName.isBlank()) cv.put("name", name)
                if (rollNo.isNotBlank() && c.getString(3).isNullOrBlank()) cv.put("roll_no", rollNo)
                if (department.isNotBlank() && c.getString(4).isNullOrBlank()) cv.put("department", department)
                if (university.isNotBlank() && c.getString(5).isNullOrBlank()) cv.put("university", university)
                if (dp.isNotBlank() && (existingAvatar.isBlank() || !existingAvatar.startsWith("/"))) {
                    cv.put("avatar_path", dp)
                }
                if (cv.size() > 0) {
                    db.update("users", cv, "id = ?", arrayOf(existingId.toString()))
                }
                return existingId
            }
        }

        val cv = ContentValues().apply {
            put("email", cleanEmail)
            put("password_hash", CampusDb.sha256("password123"))
            put("name", name.ifBlank { cleanEmail.substringBefore('@') })
            put("roll_no", rollNo)
            put("department", department.ifBlank { "Computer Science" })
            put("university", university.ifBlank { "FAST NUCES" })
            put("phone", phone)
            put("address", address)
            put("batch", if (rollNo.isNotBlank()) "Verified Student" else "CampusMart Student")
            put("avatar_path", dp.takeIf { it.isNotBlank() })
            put("verified", 1)
            put("created_at", System.currentTimeMillis())
            put("is_synced", 1)
        }
        val inserted = db.insertWithOnConflict("users", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        return if (inserted != -1L) inserted else 1L
    }

    /**
     * Returns all real registered users (excluding the logged-in user) so the user can
     * start a chat with any classmate right after they create their ID!
     */
    fun getAllOtherUsers(context: Context, currentUserId: Long): List<User> {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            "SELECT * FROM users WHERE id != ? ORDER BY CASE WHEN email LIKE '%@campus.edu' THEN 1 ELSE 0 END ASC, id DESC",
            arrayOf(currentUserId.toString())
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(userFrom(cursor))
            }
        }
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

    // ------------------------------------------------- cloud sync (AwardSpace PHP + MySQL)

    private fun pushUserToCloud(context: Context, user: User, onDone: (() -> Unit)? = null) {
        FirebaseChatManager.publishUserToFirebase(user)
        val cloud = CampusMartRepository(context)
        if (!cloud.isOnline()) {
            onDone?.invoke()
            return
        }
        val base64Dp = ImageStore.fileToBase64(user.avatarPath)
        val model = UserModel(
            id = user.id.toInt(),
            userid = user.email.ifBlank { "user_${user.id}" },
            name = user.displayName,
            rollNo = user.rollNo,
            department = user.department,
            university = user.university,
            email = user.email,
            phone = user.phone,
            address = user.address,
            dp = base64Dp
        )
        cloud.saveUserProfile(model, base64Dp) { _, synced, savedDp, _ ->
            if (synced) {
                val db = CampusDb.get(context).writableDatabase
                val cv = ContentValues().apply {
                    put("is_synced", 1)
                    if (savedDp.isNotBlank() && (user.avatarPath.isNullOrBlank() || !user.avatarPath.startsWith("/"))) {
                        put("avatar_path", savedDp)
                    }
                }
                db.update("users", cv, "id = ?", arrayOf(user.id.toString()))
            }
            onDone?.invoke()
        }
    }

    private fun pushListingToCloud(context: Context, localListingId: Long, onDone: (() -> Unit)? = null) {
        val cloud = CampusMartRepository(context)
        if (!cloud.isOnline()) {
            onDone?.invoke()
            return
        }
        val listing = getListing(context, localListingId) ?: run {
            onDone?.invoke()
            return
        }
        val seller = getUser(context, listing.sellerId)
        val sellerUid = seller?.email?.takeIf { it.isNotBlank() } ?: "user_${listing.sellerId}"
        val sellerInfo = listOf(listing.sellerUniversity, listing.sellerDepartment)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .ifBlank { "FAST NUCES" }

        val base64Image = ImageStore.fileToBase64(listing.coverPath)
        val model = ItemModel(
            title = listing.title,
            price = listing.price.toInt().toString(),
            type = if (listing.isLend) "Lend" else "Sell",
            itemCondition = listing.condition,
            description = listing.description,
            image = base64Image,
            sellerId = sellerUid,
            sellerName = listing.sellerName.ifBlank { seller?.displayName ?: "Student" },
            sellerInfo = sellerInfo,
            category = "General",
            location = listing.location
        )

        cloud.postItem(
            item = model,
            base64Image = base64Image,
            onServerId = { serverId ->
                val db = CampusDb.get(context).writableDatabase
                val cv = ContentValues().apply {
                    put("server_id", serverId)
                    put("is_synced", 1)
                }
                db.update("listings", cv, "id = ?", arrayOf(localListingId.toString()))

                // Notify all other CampusMart users in real time via Firebase!
                val priceLabel = if (listing.price <= 0.0) {
                    if (listing.isLend) "Free to borrow" else "Free"
                } else {
                    "Rs ${listing.price.toInt()}" + if (listing.isLend) " / day" else ""
                }
                FirebaseChatManager.publishFeedAlert(
                    serverId = serverId,
                    title = listing.title,
                    priceText = priceLabel,
                    mode = if (listing.isLend) "Lend" else "Sell",
                    sellerEmail = sellerUid,
                    sellerName = model.sellerName
                )
                val sess = Session(context)
                if (serverId > sess.lastSeenMaxItemId) {
                    sess.lastSeenMaxItemId = serverId
                }
            }
        ) { _, synced, _ ->
            if (synced) {
                val db = CampusDb.get(context).writableDatabase
                val cv = ContentValues().apply {
                    put("is_synced", 1)
                }
                db.update("listings", cv, "id = ?", arrayOf(localListingId.toString()))
            }
            onDone?.invoke()
        }
    }

    /**
     * Full two-way Offline <-> Cloud Sync:
     * 1. Uploads any locally created users or listings where is_synced = 0.
     * 2. Downloads all items from AwardSpace get_items.php and merges any posts
     *    created by other users/phones (or via Postman/phpMyAdmin) into local SQLite!
     */
    fun syncWithCloud(context: Context, onSynced: (() -> Unit)? = null) {
        val cloud = CampusMartRepository(context)
        if (!cloud.isOnline()) {
            onSynced?.invoke()
            return
        }

        val db = CampusDb.get(context).writableDatabase

        // 1. Push any unsynced local users
        db.rawQuery("SELECT id FROM users WHERE is_synced = 0", null).use { c ->
            while (c.moveToNext()) {
                val uid = c.getLong(0)
                getUser(context, uid)?.let { pushUserToCloud(context, it) }
            }
        }

        // 2. Push any unsynced local listings
        val unsyncedIds = mutableListOf<Long>()
        db.rawQuery("SELECT id FROM listings WHERE is_synced = 0", null).use { c ->
            while (c.moveToNext()) unsyncedIds.add(c.getLong(0))
        }

        fun pullRemoteListings() {
            // Pull all registered cloud users so every newly created account can be messaged!
            cloud.getAllUsers { remoteUsers ->
                val wdb = CampusDb.get(context).writableDatabase
                for (ru in remoteUsers) {
                    val mail = ru.email.ifBlank { ru.userid }
                    if (mail.isNotBlank() && mail != "user 1") {
                        val realEmail = if (mail.contains("@")) mail else "$mail@campusmart.edu"
                        val localUid = ensureUserByEmail(
                            db = wdb,
                            email = realEmail,
                            name = ru.name,
                            rollNo = ru.rollNo,
                            department = ru.department,
                            university = ru.university,
                            phone = ru.phone,
                            address = ru.address,
                            dp = ru.dp
                        )
                        // Automatically ensure a chat thread exists for every real cloud user so you can message them right away!
                        val activeUserId = com.example.campusmart.data.Session(context).userId
                        if (activeUserId > 0L && localUid != activeUserId) {
                            getOrCreateChat(context, activeUserId, localUid, null)
                        }
                    }
                }
                cloud.getItems { remoteItems, isFromServer ->
                    if (isFromServer) {
                        mergeRemoteItemsIntoLocalDb(context, remoteItems)
                    }
                    val me = getUser(context, com.example.campusmart.data.Session(context).userId)
                    if (me != null) {
                        FirebaseChatManager.syncCloudMessages(context, me.email) {
                            onSynced?.invoke()
                        }
                    } else {
                        onSynced?.invoke()
                    }
                }
            }
        }

        if (unsyncedIds.isEmpty()) {
            pullRemoteListings()
        } else {
            var remaining = unsyncedIds.size
            for (localId in unsyncedIds) {
                pushListingToCloud(context, localId) {
                    remaining--
                    if (remaining <= 0) pullRemoteListings()
                }
            }
        }
    }

    private fun mergeRemoteItemsIntoLocalDb(context: Context, remoteItems: List<ItemModel>) {
        val db = CampusDb.get(context).writableDatabase
        val session = Session(context)
        val wasFirstBaseline = session.lastSeenMaxItemId == 0
        var maxRemoteId = session.lastSeenMaxItemId

        for (remote in remoteItems) {
            if (remote.id <= 0) continue
            if (remote.id > maxRemoteId) maxRemoteId = remote.id

            // Check if already exists by server_id OR matching title + price + seller
            val alreadyExists = db.rawQuery(
                "SELECT id, image_paths FROM listings WHERE server_id = ? OR (LOWER(title) = LOWER(?) AND CAST(price AS INTEGER) = ? AND is_synced = 1) LIMIT 1",
                arrayOf(
                    remote.id.toString(),
                    remote.title.trim(),
                    (remote.price.replace(Regex("[^0-9.]"), "").toDoubleOrNull()?.toInt() ?: 0).toString()
                )
            ).use { c ->
                if (c.moveToFirst()) {
                    val existingId = c.getLong(0)
                    val existingImg = c.getString(1).orEmpty()
                    val cv = ContentValues().apply {
                        put("server_id", remote.id)
                        if (existingImg.isBlank() && remote.image.isNotBlank()) {
                            put("image_paths", remote.image)
                        }
                    }
                    db.update("listings", cv, "id = ?", arrayOf(existingId.toString()))
                    true
                } else {
                    false
                }
            }

            if (alreadyExists) continue

            // Ensure the remote seller exists in local users table so seller profile & direct chat work!
            val sellerLocalId = ensureRemoteSellerInLocalDb(db, remote)

            val parsedPrice = remote.price.replace(Regex("[^0-9.]"), "").toDoubleOrNull() ?: 0.0
            val mode = if (remote.type.equals("Lend", ignoreCase = true) || remote.type.equals("LEND", ignoreCase = true)) {
                Listing.MODE_LEND
            } else {
                Listing.MODE_SELL
            }

            val values = ContentValues().apply {
                put("seller_id", sellerLocalId)
                put("title", remote.title.ifBlank { "Campus Item" })
                put("description", remote.description)
                put("price", parsedPrice)
                put("mode", mode)
                put("category", remote.category.ifBlank { "General" })
                put("condition", remote.itemCondition.ifBlank { "Good" })
                put("location", remote.location.ifBlank { "Main Campus" })
                put("image_paths", remote.image)
                put("created_at", System.currentTimeMillis() + (remote.id * 1000L))
                put("active", 1)
                put("server_id", remote.id)
                put("is_synced", 1)
            }
            db.insert("listings", null, values)

            // Trigger notification if this is a genuinely new item posted after initial sync
            if (!wasFirstBaseline && remote.id > session.lastSeenMaxItemId) {
                val priceLabel = if (parsedPrice <= 0.0) {
                    if (mode == Listing.MODE_LEND) "Free to borrow" else "Free"
                } else {
                    "Rs ${parsedPrice.toInt()}" + if (mode == Listing.MODE_LEND) " / day" else ""
                }
                NotificationHelper.notifyNewListing(
                    context = context,
                    serverId = remote.id,
                    title = remote.title.ifBlank { "Campus Item" },
                    priceText = priceLabel,
                    mode = mode,
                    sellerEmail = remote.sellerId,
                    sellerName = remote.sellerName,
                    createdAt = System.currentTimeMillis()
                )
            }
        }

        if (maxRemoteId > session.lastSeenMaxItemId) {
            session.lastSeenMaxItemId = maxRemoteId
        }
    }

    // --------------------------------------------------------- notifications

    fun addNotificationIfNew(
        context: Context,
        notifKey: String,
        type: String,
        title: String,
        body: String,
        refId: String,
        peerEmail: String,
        isRead: Boolean,
        createdAt: Long
    ): Boolean {
        val db = CampusDb.get(context).writableDatabase
        val cv = ContentValues().apply {
            put("notif_key", notifKey)
            put("type", type)
            put("title", title)
            put("body", body)
            put("ref_id", refId)
            put("peer_email", peerEmail)
            put("is_read", if (isRead) 1 else 0)
            put("created_at", createdAt)
        }
        val rowId = db.insertWithOnConflict("notifications", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        return rowId != -1L
    }

    fun getNotifications(context: Context, limit: Int = 50): List<AppNotification> {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery(
            "SELECT * FROM notifications ORDER BY created_at DESC, id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        AppNotification(
                            id = c.getLong(c.getColumnIndexOrThrow("id")),
                            notifKey = c.getString(c.getColumnIndexOrThrow("notif_key")).orEmpty(),
                            type = c.getString(c.getColumnIndexOrThrow("type")).orEmpty(),
                            title = c.getString(c.getColumnIndexOrThrow("title")).orEmpty(),
                            body = c.getString(c.getColumnIndexOrThrow("body")).orEmpty(),
                            refId = c.getString(c.getColumnIndexOrThrow("ref_id")).orEmpty(),
                            peerEmail = c.getString(c.getColumnIndexOrThrow("peer_email")).orEmpty(),
                            isRead = c.getInt(c.getColumnIndexOrThrow("is_read")) == 1,
                            createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                        )
                    )
                }
            }
        }
    }

    fun getUnreadNotificationCount(context: Context): Int {
        val db = CampusDb.get(context).readableDatabase
        return db.rawQuery("SELECT COUNT(*) FROM notifications WHERE is_read = 0", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun markAllNotificationsRead(context: Context) {
        val db = CampusDb.get(context).writableDatabase
        db.execSQL("UPDATE notifications SET is_read = 1 WHERE is_read = 0")
    }

    private fun ensureRemoteSellerInLocalDb(db: SQLiteDatabase, remote: ItemModel): Long {
        val rawSellerId = remote.sellerId.trim()
        val sellerEmail = if (rawSellerId.contains("@")) {
            rawSellerId.lowercase()
        } else if (rawSellerId.isNotBlank()) {
            "${rawSellerId.lowercase().replace(" ", "_")}@campusmart.edu"
        } else {
            "${remote.sellerName.trim().lowercase().replace(" ", "_").ifBlank { "student" }}@campusmart.edu"
        }

        // Check if seller already exists by email or name
        db.rawQuery(
            "SELECT id FROM users WHERE LOWER(email) = LOWER(?) OR (LOWER(name) = LOWER(?) AND ? != '') LIMIT 1",
            arrayOf(sellerEmail, remote.sellerName.trim(), remote.sellerName.trim())
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }

        val infoParts = remote.sellerInfo.split("-", "•").map { it.trim() }.filter { it.isNotBlank() }
        val university = infoParts.getOrNull(0) ?: "FAST NUCES"
        val department = infoParts.getOrNull(1) ?: "Computer Science"

            val cv = ContentValues().apply {
                put("email", sellerEmail)
                put("password_hash", CampusDb.sha256("password123"))
                put("name", remote.sellerName.ifBlank { "CampusMart Student" })
                put("roll_no", rawSellerId.takeIf { !it.contains("@") }.orEmpty())
                put("department", department)
                put("university", university)
                put("phone", "")
                put("address", remote.location.ifBlank { "Main Campus" })
                put("batch", "Verified Student")
                put("verified", 1)
                put("created_at", System.currentTimeMillis())
                put("is_synced", 1)
            }
            val inserted = db.insertWithOnConflict("users", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            return if (inserted != -1L) inserted else 1L
        }
}
