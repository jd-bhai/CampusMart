package com.example.campusmart

data class UserModel(
    val id: Int = 0,
    val userid: String = "",
    val name: String = "",
    val rollNo: String = "",
    val department: String = "",
    val university: String = "",
    val email: String = "",
    val phone: String = "",
    val address: String = "",
    val dp: String = "",
    val fcmToken: String = "",
    val isSynced: Int = 1
)
