package com.example.campusmart

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class CampusMartDBHelper(context: Context) :
    SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    companion object {
        const val DB_NAME = "CampusMartLocal.db"
        const val DB_VERSION = 1

        // Items Table
        const val TABLE_ITEMS = "items_local"
        const val COL_LOCAL_ID = "local_id"
        const val COL_SERVER_ID = "server_id"
        const val COL_TITLE = "title"
        const val COL_PRICE = "price"
        const val COL_TYPE = "type"
        const val COL_CONDITION = "item_condition"
        const val COL_DESCRIPTION = "description"
        const val COL_IMAGE = "image" // Stores image filename (when synced) or Base64 string (when unsynced offline)
        const val COL_SELLER_ID = "seller_id"
        const val COL_SELLER_NAME = "seller_name"
        const val COL_SELLER_INFO = "seller_info"
        const val COL_IS_SYNCED = "is_synced" // 1 = synced with server, 0 = created offline waiting to upload

        // Users Table
        const val TABLE_USERS = "users_local"
        const val COL_USER_ID = "userid"
        const val COL_NAME = "name"
        const val COL_ROLL_NO = "roll_no"
        const val COL_DEPARTMENT = "department"
        const val COL_UNIVERSITY = "university"
        const val COL_EMAIL = "email"
        const val COL_PHONE = "phone"
        const val COL_DP = "dp"
        const val COL_FCM_TOKEN = "fcm_token"
    }

    override fun onCreate(db: SQLiteDatabase?) {
        val createItemsTable = """
            CREATE TABLE $TABLE_ITEMS (
                $COL_LOCAL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SERVER_ID INTEGER DEFAULT 0,
                $COL_TITLE TEXT,
                $COL_PRICE TEXT,
                $COL_TYPE TEXT,
                $COL_CONDITION TEXT,
                $COL_DESCRIPTION TEXT,
                $COL_IMAGE TEXT,
                $COL_SELLER_ID TEXT,
                $COL_SELLER_NAME TEXT,
                $COL_SELLER_INFO TEXT,
                $COL_IS_SYNCED INTEGER DEFAULT 0
            )
        """.trimIndent()

        val createUsersTable = """
            CREATE TABLE $TABLE_USERS (
                $COL_LOCAL_ID INTEGER PRIMARY KEY AUTOINCREMENT,
                $COL_SERVER_ID INTEGER DEFAULT 0,
                $COL_USER_ID TEXT UNIQUE,
                $COL_NAME TEXT,
                $COL_ROLL_NO TEXT,
                $COL_DEPARTMENT TEXT,
                $COL_UNIVERSITY TEXT,
                $COL_EMAIL TEXT,
                $COL_PHONE TEXT,
                $COL_DP TEXT,
                $COL_FCM_TOKEN TEXT,
                $COL_IS_SYNCED INTEGER DEFAULT 0
            )
        """.trimIndent()

        db?.execSQL(createItemsTable)
        db?.execSQL(createUsersTable)
    }

    override fun onUpgrade(db: SQLiteDatabase?, oldVersion: Int, newVersion: Int) {
        db?.execSQL("DROP TABLE IF EXISTS $TABLE_ITEMS")
        db?.execSQL("DROP TABLE IF EXISTS $TABLE_USERS")
        onCreate(db)
    }

    // ------------------------------------------------------------------------
    // ITEMS: Insert, Query, Update Sync Status, Replace Server Cache
    // ------------------------------------------------------------------------

    fun insertItemLocal(item: ItemModel, serverId: Int = item.id, isSynced: Int = item.isSynced): Long {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put(COL_SERVER_ID, serverId)
            put(COL_TITLE, item.title)
            put(COL_PRICE, item.price)
            put(COL_TYPE, item.type)
            put(COL_CONDITION, item.itemCondition)
            put(COL_DESCRIPTION, item.description)
            put(COL_IMAGE, item.image)
            put(COL_SELLER_ID, item.sellerId)
            put(COL_SELLER_NAME, item.sellerName)
            put(COL_SELLER_INFO, item.sellerInfo)
            put(COL_IS_SYNCED, isSynced)
        }
        return db.insert(TABLE_ITEMS, null, cv)
    }

    /**
     * Replaces all synced items in SQLite with the latest items fetched from XAMPP MySQL,
     * while keeping any unsynced offline posts (is_synced = 0) safe!
     */
    fun cacheServerItems(serverItems: List<ItemModel>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            // Only remove items that were already synced from the server
            db.delete(TABLE_ITEMS, "$COL_IS_SYNCED = 1", null)
            for (item in serverItems) {
                val cv = ContentValues().apply {
                    put(COL_SERVER_ID, item.id)
                    put(COL_TITLE, item.title)
                    put(COL_PRICE, item.price)
                    put(COL_TYPE, item.type)
                    put(COL_CONDITION, item.itemCondition)
                    put(COL_DESCRIPTION, item.description)
                    put(COL_IMAGE, item.image)
                    put(COL_SELLER_ID, item.sellerId)
                    put(COL_SELLER_NAME, item.sellerName)
                    put(COL_SELLER_INFO, item.sellerInfo)
                    put(COL_IS_SYNCED, 1)
                }
                db.insert(TABLE_ITEMS, null, cv)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Gets all items from SQLite (both offline unsynced items and cached server items).
     * Can optionally filter by type ("Sell" or "Lend") or search query.
     */
    fun getItemsLocal(type: String? = null, searchQuery: String? = null): ArrayList<ItemModel> {
        val list = ArrayList<ItemModel>()
        val db = readableDatabase

        val whereClauses = ArrayList<String>()
        val whereArgs = ArrayList<String>()

        if (!type.isNullOrBlank()) {
            whereClauses.add("LOWER($COL_TYPE) = LOWER(?)")
            whereArgs.add(type)
        }
        if (!searchQuery.isNullOrBlank()) {
            whereClauses.add("($COL_TITLE LIKE ? OR $COL_DESCRIPTION LIKE ? OR $COL_SELLER_NAME LIKE ?)")
            val q = "%$searchQuery%"
            whereArgs.add(q)
            whereArgs.add(q)
            whereArgs.add(q)
        }

        val selection = if (whereClauses.isNotEmpty()) whereClauses.joinToString(" AND ") else null
        val selectionArgs = if (whereArgs.isNotEmpty()) whereArgs.toTypedArray() else null

        // Show unsynced offline posts first, then newest server items
        val cursor = db.query(
            TABLE_ITEMS,
            null,
            selection,
            selectionArgs,
            null,
            null,
            "$COL_IS_SYNCED ASC, $COL_SERVER_ID DESC, $COL_LOCAL_ID DESC"
        )

        cursor.use { c ->
            while (c.moveToNext()) {
                val localId = c.getInt(c.getColumnIndexOrThrow(COL_LOCAL_ID))
                val serverId = c.getInt(c.getColumnIndexOrThrow(COL_SERVER_ID))
                val isSynced = c.getInt(c.getColumnIndexOrThrow(COL_IS_SYNCED))
                list.add(
                    ItemModel(
                        id = if (serverId > 0) serverId else localId,
                        title = c.getString(c.getColumnIndexOrThrow(COL_TITLE)) ?: "",
                        price = c.getString(c.getColumnIndexOrThrow(COL_PRICE)) ?: "",
                        type = c.getString(c.getColumnIndexOrThrow(COL_TYPE)) ?: "Sell",
                        itemCondition = c.getString(c.getColumnIndexOrThrow(COL_CONDITION)) ?: "Good",
                        description = c.getString(c.getColumnIndexOrThrow(COL_DESCRIPTION)) ?: "",
                        image = c.getString(c.getColumnIndexOrThrow(COL_IMAGE)) ?: "",
                        sellerId = c.getString(c.getColumnIndexOrThrow(COL_SELLER_ID)) ?: "",
                        sellerName = c.getString(c.getColumnIndexOrThrow(COL_SELLER_NAME)) ?: "",
                        sellerInfo = c.getString(c.getColumnIndexOrThrow(COL_SELLER_INFO)) ?: "",
                        isSynced = isSynced
                    )
                )
            }
        }
        return list
    }

    /**
     * Returns all items created while offline (is_synced = 0) along with their local_id.
     */
    fun getUnsyncedItems(): List<Pair<Int, ItemModel>> {
        val list = ArrayList<Pair<Int, ItemModel>>()
        val db = readableDatabase
        val cursor = db.query(
            TABLE_ITEMS,
            null,
            "$COL_IS_SYNCED = 0",
            null,
            null,
            null,
            "$COL_LOCAL_ID ASC"
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                val localId = c.getInt(c.getColumnIndexOrThrow(COL_LOCAL_ID))
                val item = ItemModel(
                    id = localId,
                    title = c.getString(c.getColumnIndexOrThrow(COL_TITLE)) ?: "",
                    price = c.getString(c.getColumnIndexOrThrow(COL_PRICE)) ?: "",
                    type = c.getString(c.getColumnIndexOrThrow(COL_TYPE)) ?: "Sell",
                    itemCondition = c.getString(c.getColumnIndexOrThrow(COL_CONDITION)) ?: "Good",
                    description = c.getString(c.getColumnIndexOrThrow(COL_DESCRIPTION)) ?: "",
                    image = c.getString(c.getColumnIndexOrThrow(COL_IMAGE)) ?: "",
                    sellerId = c.getString(c.getColumnIndexOrThrow(COL_SELLER_ID)) ?: "",
                    sellerName = c.getString(c.getColumnIndexOrThrow(COL_SELLER_NAME)) ?: "",
                    sellerInfo = c.getString(c.getColumnIndexOrThrow(COL_SELLER_INFO)) ?: "",
                    isSynced = 0
                )
                list.add(Pair(localId, item))
            }
        }
        return list
    }

    /**
     * Marks a locally queued item as synced once insert_item.php succeeds.
     */
    fun markItemSynced(localId: Int, serverId: Int, savedImageName: String) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put(COL_SERVER_ID, serverId)
            put(COL_IMAGE, savedImageName)
            put(COL_IS_SYNCED, 1)
        }
        db.update(TABLE_ITEMS, cv, "$COL_LOCAL_ID = ?", arrayOf(localId.toString()))
    }

    fun deleteItemLocalByServerId(serverId: Int) {
        val db = writableDatabase
        db.delete(TABLE_ITEMS, "$COL_SERVER_ID = ?", arrayOf(serverId.toString()))
    }

    // ------------------------------------------------------------------------
    // USERS: Save & Get Profile Locally (Offline Cache + Offline Sync Queue)
    // ------------------------------------------------------------------------

    fun saveUserLocal(user: UserModel, isSynced: Int = user.isSynced) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put(COL_SERVER_ID, user.id)
            put(COL_USER_ID, user.userid)
            put(COL_NAME, user.name)
            put(COL_ROLL_NO, user.rollNo)
            put(COL_DEPARTMENT, user.department)
            put(COL_UNIVERSITY, user.university)
            put(COL_EMAIL, user.email)
            put(COL_PHONE, user.phone)
            put(COL_DP, user.dp)
            put(COL_FCM_TOKEN, user.fcmToken)
            put(COL_IS_SYNCED, isSynced)
        }
        db.insertWithOnConflict(TABLE_USERS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getUserLocal(userid: String): UserModel? {
        val db = readableDatabase
        val cursor = db.query(
            TABLE_USERS,
            null,
            "$COL_USER_ID = ?",
            arrayOf(userid),
            null,
            null,
            null
        )
        cursor.use { c ->
            if (c.moveToFirst()) {
                return UserModel(
                    id = c.getInt(c.getColumnIndexOrThrow(COL_SERVER_ID)),
                    userid = c.getString(c.getColumnIndexOrThrow(COL_USER_ID)) ?: "",
                    name = c.getString(c.getColumnIndexOrThrow(COL_NAME)) ?: "",
                    rollNo = c.getString(c.getColumnIndexOrThrow(COL_ROLL_NO)) ?: "",
                    department = c.getString(c.getColumnIndexOrThrow(COL_DEPARTMENT)) ?: "",
                    university = c.getString(c.getColumnIndexOrThrow(COL_UNIVERSITY)) ?: "",
                    email = c.getString(c.getColumnIndexOrThrow(COL_EMAIL)) ?: "",
                    phone = c.getString(c.getColumnIndexOrThrow(COL_PHONE)) ?: "",
                    dp = c.getString(c.getColumnIndexOrThrow(COL_DP)) ?: "",
                    fcmToken = c.getString(c.getColumnIndexOrThrow(COL_FCM_TOKEN)) ?: "",
                    isSynced = c.getInt(c.getColumnIndexOrThrow(COL_IS_SYNCED))
                )
            }
        }
        return null
    }

    fun getUnsyncedUsers(): List<UserModel> {
        val list = ArrayList<UserModel>()
        val db = readableDatabase
        val cursor = db.query(
            TABLE_USERS,
            null,
            "$COL_IS_SYNCED = 0",
            null,
            null,
            null,
            null
        )
        cursor.use { c ->
            while (c.moveToNext()) {
                list.add(
                    UserModel(
                        id = c.getInt(c.getColumnIndexOrThrow(COL_SERVER_ID)),
                        userid = c.getString(c.getColumnIndexOrThrow(COL_USER_ID)) ?: "",
                        name = c.getString(c.getColumnIndexOrThrow(COL_NAME)) ?: "",
                        rollNo = c.getString(c.getColumnIndexOrThrow(COL_ROLL_NO)) ?: "",
                        department = c.getString(c.getColumnIndexOrThrow(COL_DEPARTMENT)) ?: "",
                        university = c.getString(c.getColumnIndexOrThrow(COL_UNIVERSITY)) ?: "",
                        email = c.getString(c.getColumnIndexOrThrow(COL_EMAIL)) ?: "",
                        phone = c.getString(c.getColumnIndexOrThrow(COL_PHONE)) ?: "",
                        dp = c.getString(c.getColumnIndexOrThrow(COL_DP)) ?: "",
                        fcmToken = c.getString(c.getColumnIndexOrThrow(COL_FCM_TOKEN)) ?: "",
                        isSynced = 0
                    )
                )
            }
        }
        return list
    }
}
