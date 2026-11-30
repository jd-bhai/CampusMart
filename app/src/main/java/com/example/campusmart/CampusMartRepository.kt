package com.example.campusmart

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import android.widget.ImageView
import com.android.volley.DefaultRetryPolicy
import com.android.volley.Request
import com.android.volley.toolbox.StringRequest
import com.android.volley.toolbox.Volley
import com.squareup.picasso.Picasso
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder

/**
 * Online + Offline Database & API Sync Helper for CampusMart.
 */
class CampusMartRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dbHelper = CampusMartDBHelper(appContext)
    private val requestQueue = Volley.newRequestQueue(appContext)

    companion object {
        var USE_CLOUD_BACKEND = true
        const val CLOUD_BASE_URL = "http://campusmart.atwebpages.com"

        var LAN_IP = "10.146.72.57"

        val SERVER_HOST: String
            get() = if (isEmulator()) "10.0.2.2" else LAN_IP

        val BASE_URL: String
            get() = if (USE_CLOUD_BACKEND) CLOUD_BASE_URL else "http://$SERVER_HOST/SMD/campusmart"

        val IMAGES_BASE_URL: String
            get() = "$BASE_URL/view_image.php?file="

        private fun isEmulator(): Boolean {
            return (Build.FINGERPRINT.startsWith("generic")
                    || Build.FINGERPRINT.startsWith("unknown")
                    || Build.MODEL.contains("google_sdk")
                    || Build.MODEL.contains("Emulator")
                    || Build.MODEL.contains("Android SDK built for x86")
                    || Build.MANUFACTURER.contains("Genymotion")
                    || (Build.BRAND.startsWith("generic") && Build.DEVICE.startsWith("generic"))
                    || "google_sdk" == Build.PRODUCT)
        }

        fun bitmapToBase64(bitmap: Bitmap, quality: Int = 60): String {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            return Base64.encodeToString(stream.toByteArray(), Base64.DEFAULT)
        }

        fun uriToBase64(context: Context, uri: Uri, quality: Int = 60): String {
            return try {
                val bitmap = MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                bitmapToBase64(bitmap, quality)
            } catch (e: Exception) {
                ""
            }
        }

        fun loadImage(imageField: String, imageView: ImageView, placeholderResId: Int) {
            if (imageField.isBlank()) {
                imageView.setImageResource(placeholderResId)
                return
            }

            if (imageField.startsWith("http") ||
                imageField.endsWith(".jpg", true) ||
                imageField.endsWith(".jpeg", true) ||
                imageField.endsWith(".png", true) ||
                imageField.endsWith(".webp", true)
            ) {
                val fullUrl = if (imageField.startsWith("http")) imageField else IMAGES_BASE_URL + imageField
                Picasso.get()
                    .load(fullUrl)
                    .placeholder(placeholderResId)
                    .error(placeholderResId)
                    .into(imageView)
            } else {
                try {
                    val bytes = Base64.decode(imageField, Base64.DEFAULT)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    if (bmp != null) {
                        imageView.setImageBitmap(bmp)
                    } else {
                        imageView.setImageResource(placeholderResId)
                    }
                } catch (e: Exception) {
                    imageView.setImageResource(placeholderResId)
                }
            }
        }
    }

    fun isOnline(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ========================================================================
    // 1. POST ITEM (Works Online & Offline)
    // ========================================================================

    fun postItem(
        item: ItemModel,
        base64Image: String,
        onServerId: ((Int) -> Unit)? = null,
        onResult: (success: Boolean, syncedToServer: Boolean, message: String) -> Unit
    ) {
        val itemToSave = item.copy(image = base64Image)

        if (!isOnline()) {
            dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
            onResult(true, false, "Saved offline. Will sync automatically when online.")
            return
        }

        val request = object : StringRequest(
            Request.Method.POST,
            "$BASE_URL/insert_item.php",
            { response ->
                try {
                    val obj = JSONObject(response.trim())
                    if (obj.optInt("status", 0) == 1) {
                        val serverId = obj.optInt("id", 0)
                        val savedImageName = obj.optString("image", "")
                        dbHelper.insertItemLocal(
                            itemToSave.copy(id = serverId, image = savedImageName, isSynced = 1),
                            serverId = serverId,
                            isSynced = 1
                        )
                        onServerId?.invoke(serverId)
                        onResult(true, true, obj.optString("msg", "Item posted successfully"))
                    } else {
                        dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
                        onResult(true, false, "Saved offline (${obj.optString("msg", "Server error")})")
                    }
                } catch (e: Exception) {
                    dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
                    onResult(true, false, "Saved offline. Will sync when server is reachable.")
                }
            },
            { _ ->
                dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
                onResult(true, false, "Offline mode: Item saved locally and will sync when online.")
            }
        ) {
            override fun getParams(): MutableMap<String, String> {
                return hashMapOf(
                    "title" to item.title,
                    "price" to item.price,
                    "type" to item.type,
                    "item_condition" to item.itemCondition,
                    "description" to item.description,
                    "image" to base64Image,
                    "seller_id" to item.sellerId,
                    "seller_name" to item.sellerName,
                    "seller_info" to item.sellerInfo,
                    "category" to item.category,
                    "location" to item.location
                )
            }
        }

        request.retryPolicy = DefaultRetryPolicy(
            15000,
            DefaultRetryPolicy.DEFAULT_MAX_RETRIES,
            DefaultRetryPolicy.DEFAULT_BACKOFF_MULT
        )
        requestQueue.add(request)
    }

    // ========================================================================
    // 2. GET ITEMS FOR FEED (Instant Offline SQLite + Online Server Refresh)
    // ========================================================================

    fun getItems(
        type: String? = null,
        searchQuery: String? = null,
        category: String? = null,
        onItemsLoaded: (items: ArrayList<ItemModel>, isFromServer: Boolean) -> Unit
    ) {
        val cachedItems = dbHelper.getItemsLocal(type, searchQuery, category)
        onItemsLoaded(cachedItems, false)

        if (!isOnline()) {
            return
        }

        syncPendingData {
            fetchItemsFromServer(type, searchQuery, category, onItemsLoaded)
        }
    }

    private fun fetchItemsFromServer(
        type: String?,
        searchQuery: String?,
        category: String?,
        onItemsLoaded: (items: ArrayList<ItemModel>, isFromServer: Boolean) -> Unit
    ) {
        val request = StringRequest(
            Request.Method.GET,
            "$BASE_URL/get_items.php",
            { response ->
                try {
                    val jsonObj = JSONObject(response.trim())
                    val array = jsonObj.optJSONArray("items")
                    if (array != null) {
                        val serverItems = ArrayList<ItemModel>()
                        for (i in 0 until array.length()) {
                            val obj = array.getJSONObject(i)
                            serverItems.add(
                                ItemModel(
                                    id = obj.optInt("id", 0),
                                    title = obj.optString("title", ""),
                                    price = obj.optString("price", ""),
                                    type = obj.optString("type", "Sell"),
                                    itemCondition = obj.optString("item_condition", "Good"),
                                    description = obj.optString("description", ""),
                                    image = obj.optString("image", ""),
                                    sellerId = obj.optString("seller_id", ""),
                                    sellerName = obj.optString("seller_name", ""),
                                    sellerInfo = obj.optString("seller_info", ""),
                                    category = obj.optString("category", ""),
                                    location = obj.optString("location", "Main Campus"),
                                    isSynced = 1
                                )
                            )
                        }
                        dbHelper.cacheServerItems(serverItems)
                        val updatedList = dbHelper.getItemsLocal(type, searchQuery, category)
                        onItemsLoaded(updatedList, true)
                    }
                } catch (_: Exception) {
                }
            },
            { _ ->
            }
        )

        request.retryPolicy = DefaultRetryPolicy(
            15000,
            DefaultRetryPolicy.DEFAULT_MAX_RETRIES,
            DefaultRetryPolicy.DEFAULT_BACKOFF_MULT
        )
        requestQueue.add(request)
    }

    // ========================================================================
    // 3. DELETE ITEM
    // ========================================================================

    fun deleteItem(serverId: Int, onResult: (success: Boolean, message: String) -> Unit) {
        val request = object : StringRequest(
            Request.Method.POST,
            "$BASE_URL/delete_item.php",
            { response ->
                try {
                    val obj = JSONObject(response.trim())
                    val ok = obj.optInt("status", 0) == 1
                    if (ok) {
                        dbHelper.deleteItemLocalByServerId(serverId)
                    }
                    onResult(ok, obj.optString("msg", "Deleted"))
                } catch (e: Exception) {
                    onResult(false, "Parse error: ${e.message}")
                }
            },
            { error ->
                onResult(false, "Network error: ${error.message ?: "Cannot reach server"}")
            }
        ) {
            override fun getParams(): MutableMap<String, String> {
                return hashMapOf("id" to serverId.toString())
            }
        }
        requestQueue.add(request)
    }

    // ========================================================================
    // 4. USER PROFILE SAVE & GET
    // ========================================================================

    fun saveUserProfile(
        user: UserModel,
        base64Dp: String = user.dp,
        onResult: (success: Boolean, syncedToServer: Boolean, savedDp: String, message: String) -> Unit
    ) {
        val userToSave = user.copy(dp = base64Dp)

        if (!isOnline()) {
            dbHelper.saveUserLocal(userToSave, isSynced = 0)
            onResult(true, false, base64Dp, "Profile saved offline. Will sync when online.")
            return
        }

        val request = object : StringRequest(
            Request.Method.POST,
            "$BASE_URL/save_user.php",
            { response ->
                try {
                    val obj = JSONObject(response.trim())
                    if (obj.optInt("status", 0) == 1) {
                        val savedDp = obj.optString("dp", base64Dp)
                        dbHelper.saveUserLocal(userToSave.copy(dp = savedDp, isSynced = 1), isSynced = 1)
                        onResult(true, true, savedDp, obj.optString("msg", "Profile saved"))
                    } else {
                        dbHelper.saveUserLocal(userToSave, isSynced = 0)
                        onResult(true, false, base64Dp, "Saved locally (${obj.optString("msg")})")
                    }
                } catch (e: Exception) {
                    dbHelper.saveUserLocal(userToSave, isSynced = 0)
                    onResult(true, false, base64Dp, "Saved locally. Will sync when online.")
                }
            },
            { _ ->
                dbHelper.saveUserLocal(userToSave, isSynced = 0)
                onResult(true, false, base64Dp, "Offline mode: Profile saved locally.")
            }
        ) {
            override fun getParams(): MutableMap<String, String> {
                return hashMapOf(
                    "userid" to user.userid,
                    "name" to user.name,
                    "roll_no" to user.rollNo,
                    "department" to user.department,
                    "university" to user.university,
                    "email" to user.email,
                    "phone" to user.phone,
                    "address" to user.address,
                    "dp" to base64Dp,
                    "fcm_token" to user.fcmToken
                )
            }
        }

        request.retryPolicy = DefaultRetryPolicy(15000, DefaultRetryPolicy.DEFAULT_MAX_RETRIES, DefaultRetryPolicy.DEFAULT_BACKOFF_MULT)
        requestQueue.add(request)
    }

    fun getUserProfile(
        userid: String,
        onResult: (user: UserModel?, isFromServer: Boolean) -> Unit
    ) {
        val localUser = dbHelper.getUserLocal(userid)
        if (localUser != null) {
            onResult(localUser, false)
        }

        if (!isOnline()) {
            if (localUser == null) onResult(null, false)
            return
        }

        val encodedId = URLEncoder.encode(userid, "UTF-8")
        val request = StringRequest(
            Request.Method.GET,
            "$BASE_URL/get_user.php?userid=$encodedId",
            { response ->
                try {
                    val obj = JSONObject(response.trim())
                    if (obj.optInt("status", 0) == 1 && obj.has("user")) {
                        val u = obj.getJSONObject("user")
                        val serverUser = UserModel(
                            id = u.optInt("id", 0),
                            userid = u.optString("userid", userid),
                            name = u.optString("name", ""),
                            rollNo = u.optString("roll_no", ""),
                            department = u.optString("department", ""),
                            university = u.optString("university", ""),
                            email = u.optString("email", ""),
                            phone = u.optString("phone", ""),
                            address = u.optString("address", ""),
                            dp = u.optString("dp", ""),
                            fcmToken = u.optString("fcm_token", ""),
                            isSynced = 1
                        )
                        dbHelper.saveUserLocal(serverUser, isSynced = 1)
                        onResult(serverUser, true)
                    } else if (localUser == null) {
                        onResult(null, true)
                    }
                } catch (_: Exception) {
                    if (localUser == null) onResult(null, false)
                }
            },
            { _ ->
                if (localUser == null) onResult(null, false)
            }
        )
        requestQueue.add(request)
    }

    /**
     * Fetches ALL registered users from get_user.php so every phone knows about
     * every student who has created an ID on CampusMart and can message them directly.
     */
    fun getAllUsers(onResult: (users: List<UserModel>) -> Unit) {
        if (!isOnline()) {
            onResult(emptyList())
            return
        }
        val request = StringRequest(
            Request.Method.GET,
            "$BASE_URL/get_user.php",
            { response ->
                val list = ArrayList<UserModel>()
                try {
                    val obj = JSONObject(response.trim())
                    val arr = obj.optJSONArray("users")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val u = arr.getJSONObject(i)
                            val user = UserModel(
                                id = u.optInt("id", 0),
                                userid = u.optString("userid", ""),
                                name = u.optString("name", ""),
                                rollNo = u.optString("roll_no", ""),
                                department = u.optString("department", ""),
                                university = u.optString("university", ""),
                                email = u.optString("email", ""),
                                phone = u.optString("phone", ""),
                                address = u.optString("address", ""),
                                dp = u.optString("dp", ""),
                                fcmToken = u.optString("fcm_token", ""),
                                isSynced = 1
                            )
                            dbHelper.saveUserLocal(user, isSynced = 1)
                            list.add(user)
                        }
                    }
                } catch (_: Exception) {
                }
                onResult(list)
            },
            { _ ->
                onResult(emptyList())
            }
        )
        requestQueue.add(request)
    }

    // ========================================================================
    // 5. AUTOMATIC OFFLINE -> ONLINE SYNC ENGINE
    // ========================================================================

    fun syncPendingData(onComplete: (() -> Unit)? = null) {
        if (!isOnline()) {
            onComplete?.invoke()
            return
        }

        val unsyncedUsers = dbHelper.getUnsyncedUsers()
        for (user in unsyncedUsers) {
            saveUserProfile(user, user.dp) { _, _, _, _ -> }
        }

        val unsyncedItems = dbHelper.getUnsyncedItems()
        if (unsyncedItems.isEmpty()) {
            onComplete?.invoke()
            return
        }

        var remaining = unsyncedItems.size
        for ((localId, item) in unsyncedItems) {
            val request = object : StringRequest(
                Request.Method.POST,
                "$BASE_URL/insert_item.php",
                { response ->
                    try {
                        val obj = JSONObject(response.trim())
                        if (obj.optInt("status", 0) == 1) {
                            val serverId = obj.optInt("id", 0)
                            val savedImage = obj.optString("image", item.image)
                            dbHelper.markItemSynced(localId, serverId, savedImage)
                        }
                    } catch (_: Exception) {
                    } finally {
                        remaining--
                        if (remaining <= 0) onComplete?.invoke()
                    }
                },
                { _ ->
                    remaining--
                    if (remaining <= 0) onComplete?.invoke()
                }
            ) {
                override fun getParams(): MutableMap<String, String> {
                    return hashMapOf(
                        "title" to item.title,
                        "price" to item.price,
                        "type" to item.type,
                        "item_condition" to item.itemCondition,
                        "description" to item.description,
                        "image" to item.image,
                        "seller_id" to item.sellerId,
                        "seller_name" to item.sellerName,
                        "seller_info" to item.sellerInfo,
                        "category" to item.category,
                        "location" to item.location
                    )
                }
            }
            request.retryPolicy = DefaultRetryPolicy(15000, DefaultRetryPolicy.DEFAULT_MAX_RETRIES, DefaultRetryPolicy.DEFAULT_BACKOFF_MULT)
            requestQueue.add(request)
        }
    }
}
