package com.example.campusmart

data class ItemModel(
    val id: Int = 0,
    val title: String = "",
    val price: String = "",
    val type: String = "Sell",
    val itemCondition: String = "Good",
    val description: String = "",
    val image: String = "",
    val sellerId: String = "",
    val sellerName: String = "",
    val sellerInfo: String = "",
    val isSynced: Int = 1 // 1 = synced with XAMPP MySQL, 0 = saved offline waiting to sync
)
