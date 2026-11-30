package com.example.campusmart.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.security.MessageDigest

/**
 * Local SQLite backend for CampusMart.
 *
 * Tables:
 *  - users        : accounts + student profile
 *  - listings     : items for sale / lend
 *  - chats        : conversation between two students (optionally about a listing)
 *  - messages     : chat messages (text and/or image)
 *  - saved_items  : bookmarked listings per user
 */
class CampusDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE users (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                email TEXT NOT NULL UNIQUE,
                password_hash TEXT NOT NULL,
                name TEXT NOT NULL DEFAULT '',
                roll_no TEXT NOT NULL DEFAULT '',
                department TEXT NOT NULL DEFAULT '',
                university TEXT NOT NULL DEFAULT '',
                phone TEXT NOT NULL DEFAULT '',
                address TEXT NOT NULL DEFAULT '',
                batch TEXT NOT NULL DEFAULT '',
                avatar_path TEXT,
                verified INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE listings (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                seller_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                price REAL NOT NULL DEFAULT 0,
                mode TEXT NOT NULL DEFAULT 'SELL',
                category TEXT NOT NULL DEFAULT 'General',
                condition TEXT NOT NULL DEFAULT 'Good',
                location TEXT NOT NULL DEFAULT '',
                image_paths TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                active INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE chats (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_a INTEGER NOT NULL,
                user_b INTEGER NOT NULL,
                listing_id INTEGER,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE messages (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                chat_id INTEGER NOT NULL,
                sender_id INTEGER NOT NULL,
                text TEXT NOT NULL DEFAULT '',
                image_path TEXT,
                created_at INTEGER NOT NULL,
                read INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE saved_items (
                user_id INTEGER NOT NULL,
                listing_id INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                PRIMARY KEY (user_id, listing_id)
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS notifications (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                notif_key TEXT NOT NULL UNIQUE,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                body TEXT NOT NULL,
                ref_id TEXT NOT NULL DEFAULT '',
                peer_email TEXT NOT NULL DEFAULT '',
                is_read INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_listings_mode ON listings(mode, active)")
        db.execSQL("CREATE INDEX idx_messages_chat ON messages(chat_id, created_at)")

        seedDemoData(db)
    }

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        if (!db.isReadOnly) {
            ensureSyncColumns(db)
        }
    }

    private fun ensureSyncColumns(db: SQLiteDatabase) {
        runCatching { db.execSQL("ALTER TABLE listings ADD COLUMN server_id INTEGER NOT NULL DEFAULT 0") }
        runCatching { db.execSQL("ALTER TABLE listings ADD COLUMN is_synced INTEGER NOT NULL DEFAULT 1") }
        runCatching { db.execSQL("ALTER TABLE users ADD COLUMN is_synced INTEGER NOT NULL DEFAULT 1") }
        runCatching {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS notifications (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    notif_key TEXT NOT NULL UNIQUE,
                    type TEXT NOT NULL,
                    title TEXT NOT NULL,
                    body TEXT NOT NULL,
                    ref_id TEXT NOT NULL DEFAULT '',
                    peer_email TEXT NOT NULL DEFAULT '',
                    is_read INTEGER NOT NULL DEFAULT 0,
                    created_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS notifications")
        db.execSQL("DROP TABLE IF EXISTS saved_items")
        db.execSQL("DROP TABLE IF EXISTS messages")
        db.execSQL("DROP TABLE IF EXISTS chats")
        db.execSQL("DROP TABLE IF EXISTS listings")
        db.execSQL("DROP TABLE IF EXISTS users")
        onCreate(db)
    }

    /**
     * Seeds a handful of student accounts and marketplace listings so every
     * screen has realistic content on first launch.
     *
     * Demo credentials: any seeded email with password "password123".
     */
    private fun seedDemoData(db: SQLiteDatabase) {
        val now = System.currentTimeMillis()
        val password = sha256("password123")

        val users = listOf(
            arrayOf("sara@campus.edu", "Sara Khan", "22K-4567", "Computer Science", "FAST NUCES Lahore", "0321-1234567", "Hostel Block A", "2022 • Semester 7"),
            arrayOf("ali@campus.edu", "Ali Raza", "22K-1188", "Software Engineering", "FAST NUCES Lahore", "0300-7654321", "Hostel Block C", "2022 • Semester 7"),
            arrayOf("hamza@campus.edu", "Hamza Ahmed", "21K-3320", "Electrical Engineering", "UET Lahore", "0333-1122334", "Iqbal Town", "2021 • Semester 8"),
            arrayOf("ayesha@campus.edu", "Ayesha Malik", "23K-8890", "Business Administration", "LUMS Lahore", "0345-9988776", "DHA Phase 4", "2023 • Semester 5"),
            arrayOf("usman@campus.edu", "Usman Tariq", "21K-7742", "Mechanical Engineering", "UET Lahore", "0311-4455667", "Gulberg III", "2021 • Semester 8")
        )

        users.forEach { u ->
            db.execSQL(
                "INSERT INTO users (email, password_hash, name, roll_no, department, university, phone, address, batch, verified, created_at) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 1, ?)",
                arrayOf<Any?>(u[0], password, u[1], u[2], u[3], u[4], u[5], u[6], u[7], now)
            )
        }

        // sellerId, title, description, price, mode, condition, location
        val listings = listOf(
            arrayOf<Any?>(1, "Calculus Early Transcendentals", "8th edition, minor highlights. Selling as I'm graduating. Pickup from the main campus library or hostel.", 1800.0, Listing.MODE_SELL, "Very good", "Main Campus • 2km"),
            arrayOf<Any?>(1, "Wireless Headphones", "Over-ear Bluetooth headphones with noise cancellation. Comes with the charging cable.", 1200.0, Listing.MODE_SELL, "Like new", "Hostel Block B • 1km"),
            arrayOf<Any?>(2, "Casio fx-991 Calculator", "Scientific calculator, all functions working. Ideal for engineering courses.", 2500.0, Listing.MODE_SELL, "Good", "Main Campus • 1km"),
            arrayOf<Any?>(2, "Study Desk Lamp", "Adjustable LED desk lamp with three brightness levels.", 500.0, Listing.MODE_SELL, "Brand new", "Hostel Block C • 2km"),
            arrayOf<Any?>(3, "Harvard Economics Textbooks", "Complete set for the economics semester, barely used.", 600.0, Listing.MODE_SELL, "Like new", "Main Campus • 3km"),
            arrayOf<Any?>(3, "Arduino Starter Kit", "Uno board, sensors, breadboard and jumper wires. Everything still in the box.", 3000.0, Listing.MODE_SELL, "Brand new", "Main Campus • 2km"),
            arrayOf<Any?>(4, "Scientific Calculator", "Available to borrow for a day. Return the same evening please.", 300.0, Listing.MODE_LEND, "Good", "Main Campus • 1km"),
            arrayOf<Any?>(4, "Desk Lamp", "Study lamp on loan for exam weeks.", 500.0, Listing.MODE_LEND, "Very good", "DHA Phase 4 • 4km"),
            arrayOf<Any?>(5, "Cricket Kit", "Bat, pads and gloves. Lend for a weekend match.", 250.0, Listing.MODE_LEND, "Good", "Main Campus • 2km"),
            arrayOf<Any?>(5, "Lab Coat", "Medium size lab coat, freshly washed. Free to borrow.", 0.0, Listing.MODE_LEND, "Like new", "Main Campus • 1km"),
            arrayOf<Any?>(1, "Engineering Textbooks", "Bundle of first-year engineering books.", 850.0, Listing.MODE_SELL, "Very good", "Main Campus • 2km"),
            arrayOf<Any?>(3, "Calculus Textbook", "9th edition, no torn pages. Good condition.", 300.0, Listing.MODE_LEND, "Good", "Main Campus • 2km")
        )

        listings.forEachIndexed { index, l ->
            db.execSQL(
                "INSERT INTO listings (seller_id, title, description, price, mode, category, condition, location, image_paths, created_at, active) " +
                    "VALUES (?, ?, ?, ?, ?, 'General', ?, ?, '', ?, 1)",
                arrayOf<Any?>(
                    l[0], l[1], l[2], l[3], l[4], l[5], l[6],
                    now - (index * 3_600_000L)
                )
            )
        }
    }

    companion object {
        const val NAME = "campusmart.db"
        const val VERSION = 1

        @Volatile
        private var instance: CampusDb? = null

        fun get(context: Context): CampusDb =
            instance ?: synchronized(this) {
                instance ?: CampusDb(context).also { instance = it }
            }

        fun sha256(raw: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
            val bytes = digest.digest(raw.toByteArray(Charsets.UTF_8))
            return bytes.joinToString("") { String.format("%02x", it) }
        }
    }
}
