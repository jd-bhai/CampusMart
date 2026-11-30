package com.example.campusmart.data

/**
 * Core data models used across the app.
 * They mirror the rows stored by [CampusDb].
 */
data class User(
    val id: Long,
    val email: String,
    val name: String = "",
    val rollNo: String = "",
    val department: String = "",
    val university: String = "",
    val phone: String = "",
    val address: String = "",
    val batch: String = "",
    val avatarPath: String? = null,
    val verified: Boolean = false
) {
    val displayName: String
        get() = name.ifBlank { email.substringBefore('@') }

    val profileComplete: Boolean
        get() = name.isNotBlank() && rollNo.isNotBlank() && department.isNotBlank()
}

data class Listing(
    val id: Long,
    val sellerId: Long,
    val sellerName: String,
    val sellerDepartment: String,
    val sellerUniversity: String,
    val sellerAvatar: String?,
    val title: String,
    val description: String,
    val price: Double,
    val mode: String,
    val condition: String,
    val location: String,
    val imagePaths: List<String>,
    val createdAt: Long
) {
    val isLend: Boolean get() = mode == MODE_LEND
    val coverPath: String? get() = imagePaths.firstOrNull()

    companion object {
        const val MODE_SELL = "SELL"
        const val MODE_LEND = "LEND"
    }
}

data class ChatThread(
    val id: Long,
    val peer: User,
    val lastMessage: String,
    val lastTime: Long,
    val listingId: Long?
)

data class Message(
    val id: Long,
    val chatId: Long,
    val senderId: Long,
    val text: String,
    val imagePath: String?,
    val createdAt: Long
)

data class AppNotification(
    val id: Long,
    val notifKey: String,
    val type: String, // "MESSAGE" or "ITEM"
    val title: String,
    val body: String,
    val refId: String,
    val peerEmail: String,
    val isRead: Boolean,
    val createdAt: Long
) {
    companion object {
        const val TYPE_MESSAGE = "MESSAGE"
        const val TYPE_ITEM = "ITEM"
    }
}
