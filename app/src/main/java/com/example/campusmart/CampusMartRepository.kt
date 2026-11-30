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
 *
 * Works seamlessly both online (XAMPP PHP + MySQL via Volley) and offline (Local SQLite):
 * - Posting an item or saving a profile while offline saves it into SQLite with is_synced = 0.
 * - Calling syncPendingData() (or loading the feed while online) automatically uploads any
 *   offline-created items/profiles to XAMPP MySQL and marks them is_synced = 1.
 * - Loading items immediately returns cached SQLite items first (so the app works offline)
 *   and then updates from get_items.php when online.
 */
class CampusMartRepository(context: Context) {

    private val appContext = context.applicationContext
    private val dbHelper = CampusMartDBHelper(appContext)
    private val requestQueue = Volley.newRequestQueue(appContext)

    companion object {
        /**
         * Live 24/7 Cloud Backend hosted on AwardSpace (works from anywhere for you and your partners!).
         * Set USE_CLOUD_BACKEND = false only if you want to test strictly against local XAMPP offline.
         */
        var USE_CLOUD_BACKEND = true
        const val CLOUD_BASE_URL = "http://campusmart.atwebpages.com"

        /**
         * Change LAN_IP if testing against local XAMPP on a physical phone over Wi-Fi.
         * On the Android Emulator, 10.0.2.2 automatically points to your PC's localhost XAMPP!
         */
        var LAN_IP = "10.146.72.57"

        val SERVER_HOST: String
            get() = if (isEmulator()) "10.0.2.2" else LAN_IP

        val BASE_URL: String
            get() = if (USE_CLOUD_BACKEND) CLOUD_BASE_URL else "http://$SERVER_HOST/SMD/campusmart"

        val IMAGES_BASE_URL: String
            get() = "$BASE_URL/images/"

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

        /**
         * Helper 1: Convert a Bitmap into a Base64 String (just like add.kt in class).
         */
        fun bitmapToBase64(bitmap: Bitmap, quality: Int = 60): String {
            val stream = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
            return Base64.encodeToString(stream.toByteArray(), Base64.DEFAULT)
        }

        /**
         * Helper 2: Convert a gallery image Uri directly into a Base64 String.
         */
        fun uriToBase64(context: Context, uri: Uri, quality: Int = 60): String {
            return try {
                val bitmap = MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                bitmapToBase64(bitmap, quality)
            } catch (e: Exception) {
                ""
            }
        }

        /**
         * Helper 3: Load either a server filename ("item_654a.jpg"), full URL ("http..."),
         * or an offline Base64 image string into an ImageView using Picasso or BitmapFactory.
         */
        fun loadImage(imageField: String, imageView: ImageView, placeholderResId: Int) {
            if (imageField.isBlank()) {
                imageView.setImageResource(placeholderResId)
                return
            }

            // If it's a server filename (.jpg / .png / .webp) or full http URL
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
                // Offline unsynced item where imageField is still a Base64 string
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

    /**
     * Checks if the phone currently has an active internet/Wi-Fi connection.
     */
    fun isOnline(): Boolean {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = cm.activeNetwork ?: return false
        val capabilities = cm.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    // ========================================================================
    // 1. POST ITEM (Works Online & Offline)
    // ========================================================================

    /**
     * Posts a Sell/Lend item.
     * - If ONLINE: uploads to insert_item.php via Volley AND caches in SQLite with is_synced = 1.
     * - If OFFLINE (or if server is unreachable): saves in SQLite with is_synced = 0 so it
     *   immediately shows in the local feed and automatically syncs when internet returns.
     */
    fun postItem(
        item: ItemModel,
        base64Image: String,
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
                        onResult(true, true, obj.optString("msg", "Item posted successfully"))
                    } else {
                        // Server returned status 0 -> save offline so user doesn't lose data
                        dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
                        onResult(true, false, "Saved offline (${obj.optString("msg", "Server error")})")
                    }
                } catch (e: Exception) {
                    dbHelper.insertItemLocal(itemToSave, serverId = 0, isSynced = 0)
                    onResult(true, false, "Saved offline. Will sync when server is reachable.")
                }
            },
            { _ ->
                // Network/timeout failure -> save to SQLite with is_synced = 0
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
                    "seller_info" to item.sellerInfo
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

    /**
     * Loads items for Home, BuySell ("Sell"), BorrowLend ("Lend"), Marketplace, or Search.
     * 1. Immediately returns cached SQLite items so the UI works offline with zero delay.
     * 2. If online, first syncs any pending offline items (is_synced = 0), then fetches
     *    all users' latest items from get_items.php, updates SQLite, and calls onItemsLoaded again.
     */
    fun getItems(
        type: String? = null,
        searchQuery: String? = null,
        onItemsLoaded: (items: ArrayList<ItemModel>, isFromServer: Boolean) -> Unit
    ) {
        // Step 1: Return local SQLite cache right away (offline-first)
        val cachedItems = dbHelper.getItemsLocal(type, searchQuery)
        onItemsLoaded(cachedItems, false)

        if (!isOnline()) {
            return
        }

        // Step 2: Sync any pending offline posts first, then fetch latest feed from XAMPP
        syncPendingData {
            fetchItemsFromServer(type, searchQuery, onItemsLoaded)
        }
    }

    private fun fetchItemsFromServer(
        type: String?,
        searchQuery: String?,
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
                                    isSynced = 1
                                )
                            )
                        }
                        // Update local SQLite cache with all items from server
                        dbHelper.cacheServerItems(serverItems)
                        // Query SQLite with requested filter (includes any remaining unsynced items + fresh server items)
                        val updatedList = dbHelper.getItemsLocal(type, searchQuery)
                        onItemsLoaded(updatedList, true)
                    }
                } catch (_: Exception) {
                    // Keep showing SQLite cached data if JSON parsing fails
                }
            },
            { _ ->
                // Keep showing SQLite cached data if server is unreachable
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
    // 4. USER PROFILE SAVE & GET (For CreateProfile, EditProfile, and Seller Profile)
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
                    "dp" to base64Dp,
                    "fcm_token" to user.fcmToken
                )
            }
        }

        request.retryPolicy = DefaultRetryPolicy(15000, DefaultRetryPolicy.DEFAULT_MAX_RETRIES, DefaultRetryPolicy.DEFAULT_BACKOFF_MULT)
        requestQueue.add(request)
    }

    /**
     * Fetches any user's profile by userid (so anyone opening a Seller's profile sees their
     * Name, Roll No, Department, University/Batch, Profile Picture, and can click "Message").
     */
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

    // ========================================================================
    // 5. AUTOMATIC OFFLINE -> ONLINE SYNC ENGINE
    // ========================================================================

    /**
     * Uploads all offline-created items (is_synced = 0) and offline profile updates
     * from SQLite to the XAMPP MySQL database.
     */
    fun syncPendingData(onComplete: (() -> Unit)? = null) {
        if (!isOnline()) {
            onComplete?.invoke()
            return
        }

        // Sync any unsynced user profiles
        val unsyncedUsers = dbHelper.getUnsyncedUsers()
        for (user in unsyncedUsers) {
            saveUserProfile(user, user.dp) { _, _, _, _ -> }
        }

        // Sync any unsynced items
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
                        "seller_info" to item.sellerInfo
                    )
                }
            }
            request.retryPolicy = DefaultRetryPolicy(15000, DefaultRetryPolicy.DEFAULT_MAX_RETRIES, DefaultRetryPolicy.DEFAULT_BACKOFF_MULT)
            requestQueue.add(request)
        }
    }
}
