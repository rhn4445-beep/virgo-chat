package com.virgo.chat.data.network

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.TimeUnit

object VirgoApiClient {
    private const val DEFAULT_BASE_URL = "https://virgo-chat-n860.onrender.com"
    private const val DEFAULT_WS_BASE_URL = "wss://virgo-chat-n860.onrender.com"
    private const val REMOTE_CONFIG_URL = "https://raw.githubusercontent.com/rhn4445-beep/virgo-chat/main/server.json"

    @Volatile var BASE_URL: String = DEFAULT_BASE_URL
    @Volatile var WS_BASE_URL: String = DEFAULT_WS_BASE_URL
    @Volatile var AUTH_TOKEN: String = ""

    fun initServerEndpoint(context: Context) {
        val prefs = context.getSharedPreferences("virgo_server_cfg", Context.MODE_PRIVATE)
        val savedBase = prefs.getString("baseUrl", null)?.trim()?.trimEnd('/')
        val savedWs = prefs.getString("wsUrl", null)?.trim()?.trimEnd('/')
        if (!savedBase.isNullOrBlank() && savedBase.startsWith("https://")) {
            BASE_URL = savedBase
            WS_BASE_URL = if (!savedWs.isNullOrBlank() && savedWs.startsWith("wss://")) savedWs else savedBase.replaceFirst("https://", "wss://")
        }
    }

    suspend fun refreshServerEndpoint(context: Context): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val client = httpClient.newBuilder()
                .connectTimeout(3, TimeUnit.SECONDS)
                .readTimeout(3, TimeUnit.SECONDS)
                .build()
            val req = Request.Builder().url("$REMOTE_CONFIG_URL?t=${System.currentTimeMillis()}").get().build()
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@runCatching false
                val obj = JSONObject(res.body?.string().orEmpty())
                val nextBase = obj.optString("baseUrl", "").trim().trimEnd('/')
                val nextWs = obj.optString("wsUrl", "").trim().trimEnd('/')
                if (nextBase.startsWith("https://")) {
                    val resolvedWs = if (nextWs.startsWith("wss://")) nextWs else nextBase.replaceFirst("https://", "wss://")
                    BASE_URL = nextBase
                    WS_BASE_URL = resolvedWs
                    context.getSharedPreferences("virgo_server_cfg", Context.MODE_PRIVATE).edit()
                        .putString("baseUrl", nextBase)
                        .putString("wsUrl", resolvedWs)
                        .apply()
                    return@runCatching true
                }
                false
            }
        }.getOrDefault(false)
    }

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val token = AUTH_TOKEN
            val orig = chain.request()
            val isVirgoApi = orig.url.toString().startsWith(BASE_URL)
            val req = if (isVirgoApi && token.isNotBlank() && orig.header("Authorization") == null) {
                orig.newBuilder().header("Authorization", "Bearer $token").build()
            } else {
                orig
            }
            chain.proceed(req)
        }
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    val wsHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private val uploadHttpClient: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor { chain ->
            val token = AUTH_TOKEN
            val orig = chain.request()
            val isVirgoApi = orig.url.toString().startsWith(BASE_URL)
            val req = if (isVirgoApi && token.isNotBlank() && orig.header("Authorization") == null) {
                orig.newBuilder().header("Authorization", "Bearer $token").build()
            } else {
                orig
            }
            chain.proceed(req)
        }
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    data class AuthResult(val ok: Boolean, val userId: String = "", val token: String = "", val error: String = "")
    data class UploadResult(val ok: Boolean, val url: String = "", val fileName: String = "", val fileSize: Long = 0L, val error: String = "")
    data class MomentItem(val id: String, val userId: String, val displayName: String, val text: String, val mediaUrl: String, val createdAt: Long)
    data class LibraResult(val ok: Boolean, val reply: String = "", val pinRequired: Boolean = false, val error: String = "")
    data class LibraMemoryItem(val id: String, val category: String, val fact: String, val createdAt: Long)

    suspend fun loginWithPin(userId: String, pin: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("userId", userId.trim().lowercase())
                put("pin", pin.trim())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/login").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) {
                    val err = runCatching { JSONObject(raw).optString("error", raw) }.getOrDefault(raw)
                    return@withContext AuthResult(false, error = err.ifBlank { "HTTP ${res.code}" })
                }
                val json = JSONObject(raw)
                AuthResult(
                    ok = true,
                    userId = json.optString("userId", userId.trim().lowercase()),
                    token = json.optString("token", "")
                )
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Network error")
        }
    }

    suspend fun sendEmailOtp(email: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply { put("email", email.trim().lowercase()) }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/send-otp").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext false to raw.ifBlank { "HTTP ${res.code}" }
                true to "OTP sent"
            }
        } catch (e: Exception) {
            false to (e.message ?: "Failed sending OTP")
        }
    }

    suspend fun loginWithPhoneEmailJson(userJsonUrl: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("user_json_url", userJsonUrl.trim())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/phone-email-json").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext AuthResult(false, error = raw.ifBlank { "HTTP ${res.code}" })
                val json = JSONObject(raw)
                AuthResult(
                    ok = true,
                    userId = json.optString("userId", ""),
                    token = json.optString("token", "")
                )
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Phone verification failed")
        }
    }

    suspend fun loginWithPhoneEmailToken(accessToken: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("access_token", accessToken.trim())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/phone-email-token").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext AuthResult(false, error = raw.ifBlank { "HTTP ${res.code}" })
                val json = JSONObject(raw)
                AuthResult(
                    ok = true,
                    userId = json.optString("userId", ""),
                    token = json.optString("token", "")
                )
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Phone verification failed")
        }
    }

    suspend fun loginWithVerifiedPhone(phone: String, firebaseUid: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("phone", phone.trim())
                put("firebaseUid", firebaseUid.trim())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/phone-login").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext AuthResult(false, error = raw.ifBlank { "HTTP ${res.code}" })
                val json = JSONObject(raw)
                AuthResult(
                    ok = true,
                    userId = json.optString("userId", phone.trim()),
                    token = json.optString("token", "")
                )
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Phone login failed")
        }
    }

    suspend fun verifyEmailOtp(email: String, otp: String): AuthResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("email", email.trim().lowercase())
                put("otp", otp.trim())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/auth/verify-otp").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext AuthResult(false, error = raw.ifBlank { "HTTP ${res.code}" })
                val json = JSONObject(raw)
                AuthResult(
                    ok = true,
                    userId = json.optString("userId", email.trim().lowercase()),
                    token = json.optString("token", "")
                )
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Verify failed")
        }
    }

    suspend fun uploadFile(context: Context, uri: Uri): UploadResult = withContext(Dispatchers.IO) {
        try {
            val cr = context.contentResolver
            val mime = cr.getType(uri) ?: "application/octet-stream"
            var fileName = "attachment"
            var fileSize = -1L
            cr.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                    if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                }
            }
            if (fileSize > 100L * 1024L * 1024L) {
                return@withContext UploadResult(false, error = "File exceeds 100 MB limit")
            }
            if (mime.startsWith("image/")) {
                val rawBytes = cr.openInputStream(uri)?.use { it.readBytes() }
                    ?: return@withContext UploadResult(false, error = "Cannot read file")
                val (uploadBytes, finalName, finalMime) = compressImageBytesIfNeeded(rawBytes, fileName, mime)
                return@withContext uploadBytes(uploadBytes, finalName, finalMime)
            }

            // Stream large files (videos, audio, documents) in 64KB chunks to avoid OutOfMemoryError
            val mediaType = mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
            val streamBody = object : RequestBody() {
                override fun contentType() = mediaType
                override fun contentLength() = if (fileSize > 0) fileSize else -1L
                override fun writeTo(sink: BufferedSink) {
                    cr.openInputStream(uri)?.use { input ->
                        val buf = ByteArray(65536)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            sink.write(buf, 0, read)
                        }
                    } ?: throw java.io.IOException("Cannot open file stream")
                }
            }
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, streamBody)
                .build()
            val req = Request.Builder().url("$BASE_URL/upload").post(multipart).build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext UploadResult(false, error = "Upload HTTP ${res.code}")
                val json = JSONObject(raw)
                val path = json.optString("url", "")
                val fullUrl = if (path.startsWith("/")) "$BASE_URL$path" else path
                UploadResult(
                    ok = fullUrl.isNotBlank(),
                    url = fullUrl,
                    fileName = json.optString("fileName", fileName),
                    fileSize = json.optLong("fileSize", if (fileSize > 0) fileSize else 0L)
                )
            }
        } catch (t: Throwable) {
            UploadResult(false, error = t.message ?: "Upload failed")
        }
    }

    suspend fun uploadLocalFile(file: File, mime: String): UploadResult = withContext(Dispatchers.IO) {
        try {
            uploadBytes(file.readBytes(), file.name, mime)
        } catch (e: Exception) {
            UploadResult(false, error = e.message ?: "Upload failed")
        }
    }

    suspend fun uploadBytes(bytes: ByteArray, fileName: String, mime: String): UploadResult = withContext(Dispatchers.IO) {
        try {
            val mediaType = mime.toMediaTypeOrNull() ?: "application/octet-stream".toMediaType()
            val filePart = bytes.toRequestBody(mediaType)
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, filePart)
                .build()

            val req = Request.Builder().url("$BASE_URL/upload").post(multipart).build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                if (!res.isSuccessful) return@withContext UploadResult(false, error = "Upload HTTP ${res.code}")
                val json = JSONObject(raw)
                val path = json.optString("url", "")
                val fullUrl = if (path.startsWith("/")) "$BASE_URL$path" else path
                UploadResult(
                    ok = fullUrl.isNotBlank(),
                    url = fullUrl,
                    fileName = json.optString("fileName", fileName),
                    fileSize = json.optLong("fileSize", bytes.size.toLong())
                )
            }
        } catch (e: Exception) {
            UploadResult(false, error = e.message ?: "Upload failed")
        }
    }

    private fun compressImageBytesIfNeeded(raw: ByteArray, name: String, mime: String): Triple<ByteArray, String, String> {
        val isImage = mime.startsWith("image/") && !mime.contains("gif")
        if (!isImage || raw.size <= 450_000) return Triple(raw, name, mime)
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds)
            val maxDim = 1920
            var sample = 1
            while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeByteArray(raw, 0, raw.size, opts) ?: return Triple(raw, name, mime)
            val w = bmp.width
            val h = bmp.height
            val scaled = if (w > maxDim || h > maxDim) {
                val ratio = minOf(maxDim.toFloat() / w, maxDim.toFloat() / h)
                Bitmap.createScaledBitmap(bmp, (w * ratio).toInt().coerceAtLeast(1), (h * ratio).toInt().coerceAtLeast(1), true)
            } else bmp

            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 85, baos)
            if (scaled !== bmp) scaled.recycle()
            bmp.recycle()
            val out = baos.toByteArray()
            if (out.isNotEmpty() && out.size < raw.size) {
                val jpgName = name.substringBeforeLast('.') + ".jpg"
                Triple(out, jpgName, "image/jpeg")
            } else {
                Triple(raw, name, mime)
            }
        } catch (_: Exception) {
            Triple(raw, name, mime)
        }
    }

    data class ProfileSummary(val avatarUrl: String, val about: String, val lastSeen: Long)
    val profileCache = mutableStateMapOf<String, ProfileSummary>()

    suspend fun getProfile(userId: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/profile?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val obj = JSONObject(res.body?.string().orEmpty())
                var av = obj.optString("avatarUrl", "")
                if (av.startsWith("/")) av = "$BASE_URL$av"
                profileCache[userId] = ProfileSummary(
                    avatarUrl = av,
                    about = obj.optString("about", ""),
                    lastSeen = obj.optLong("lastSeen", 0L)
                )
                obj
            }
        } catch (_: Exception) {
            null
        }
    }

    suspend fun ensureProfileCached(userId: String) {
        if (userId.isBlank() || profileCache.containsKey(userId)) return
        getProfile(userId)
    }

    suspend fun getPresence(userId: String): Pair<Boolean, Long> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/presence?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext false to 0L
                val obj = JSONObject(res.body?.string().orEmpty())
                val isOnline = obj.optString("status", "offline") == "online"
                val ls = obj.optLong("last_seen", 0L)
                isOnline to ls
            }
        } catch (_: Exception) {
            false to 0L
        }
    }

    suspend fun setPresence(userId: String, online: Boolean) = withContext(Dispatchers.IO) {
        try {
            val uid = userId.trim()
            if (uid.isEmpty()) return@withContext
            val path = if (online) "/api/presence/online" else "/api/presence/offline"
            val body = JSONObject().apply { put("userId", uid) }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL$path").post(body).build()
            httpClient.newCall(req).execute().close()
        } catch (_: Exception) {
        }
    }

    suspend fun getMomentsFeed(userId: String): List<MomentItem> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/moments/feed?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONArray(res.body?.string().orEmpty())
                val list = mutableListOf<MomentItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    var mediaUrl = o.optString("mediaUrl", "")
                    if (mediaUrl.startsWith("/")) mediaUrl = "$BASE_URL$mediaUrl"
                    list.add(
                        MomentItem(
                            id = o.optString("id", "$i"),
                            userId = o.optString("userId", ""),
                            displayName = o.optString("displayName", o.optString("userId", "")),
                            text = o.optString("caption", o.optString("text", "")),
                            mediaUrl = mediaUrl,
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                }
                list
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun createMoment(userId: String, mediaUrl: String, mediaType: String, caption: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("userId", userId.trim().lowercase())
                put("mediaUrl", mediaUrl)
                put("mediaType", mediaType)
                put("caption", caption)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/moments/create").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun viewMoment(momentId: String, viewerId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("momentId", momentId)
                put("viewerId", viewerId.trim().lowercase())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/moments/view").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun likeMoment(momentId: String, userId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("momentId", momentId)
                put("userId", userId.trim().lowercase())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/moments/like").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteMoment(momentId: String, userId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("momentId", momentId)
                put("userId", userId.trim().lowercase())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/moments/delete").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun getMomentViewers(momentId: String): List<String> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/moments/viewers?momentId=${Uri.encode(momentId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONArray(res.body?.string().orEmpty())
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i)
                    val v = o?.optString("viewerId", o.optString("userId", "")) ?: arr.optString(i, "")
                    if (v.isNotBlank()) out.add(v)
                }
                out
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun getServerVersion(): String? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/version?t=${System.currentTimeMillis()}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                JSONObject(res.body?.string().orEmpty()).optString("version", "")
            }
        } catch (_: Exception) {
            null
        }
    }

    fun registerFcmTokenSync(userId: String, token: String): Boolean {
        return try {
            val uid = userId.trim()
            val tok = token.trim()
            if (uid.isEmpty() || tok.isEmpty()) return false
            val body = JSONObject().apply {
                put("userId", uid)
                put("token", tok)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/fcm/register").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun registerFcmToken(userId: String, token: String): Boolean = withContext(Dispatchers.IO) {
        registerFcmTokenSync(userId, token)
    }

    suspend fun unregisterFcmToken(userId: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val uid = userId.trim()
            if (uid.isEmpty()) return@withContext false
            val body = JSONObject().apply {
                put("userId", uid)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/fcm/unregister").post(body).build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun askLibra(
        userId: String,
        prompt: String,
        context: String = "",
        action: String = "ask",
        pin: String = ""
    ): LibraResult = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("userId", userId)
                put("prompt", prompt)
                put("context", context)
                put("action", action)
                if (pin.isNotBlank()) put("pin", pin)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/libra/ask").post(body).build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                LibraResult(
                    ok = obj.optBoolean("ok", false),
                    reply = obj.optString("reply", ""),
                    pinRequired = obj.optBoolean("pinRequired", false),
                    error = obj.optString("error", "")
                )
            }
        } catch (e: Exception) {
            LibraResult(false, error = e.message ?: "Libra request failed")
        }
    }

    suspend fun getLibraMemories(userId: String): List<LibraMemoryItem> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/libra/memories?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(res.body?.string().orEmpty()).optJSONArray("memories") ?: return@withContext emptyList()
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    LibraMemoryItem(
                        id = o.optString("id", ""),
                        category = o.optString("category", "note"),
                        fact = o.optString("fact", ""),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun saveLibraMemory(userId: String, fact: String, category: String = "chat"): Boolean = withContext(Dispatchers.IO) {
        try {
            val body = JSONObject().apply {
                put("userId", userId)
                put("category", category)
                put("fact", fact)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/libra/memories").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                res.isSuccessful && JSONObject(res.body?.string().orEmpty()).optBoolean("ok", false)
            }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun deleteLibraMemory(id: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/libra/memories?id=${Uri.encode(id)}").delete().build()
            httpClient.newCall(req).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    suspend fun uploadCloudBackup(userId: String, encryptedData: String, messageCount: Int): Result<Long> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("userId", userId)
                put("backupData", encryptedData)
                put("messageCount", messageCount)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/backup").post(body).build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "Cloud backup failed"))
                obj.optLong("updatedAt", System.currentTimeMillis())
            }
        }
    }

    suspend fun downloadCloudBackup(userId: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url("$BASE_URL/api/backup?userId=${Uri.encode(userId)}").get().build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "No cloud backup found"))
                obj.getString("backupData")
            }
        }
    }

    suspend fun createGroup(name: String, creatorId: String, members: List<String>): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("name", name)
                put("creatorId", creatorId)
                put("members", JSONArray(members))
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/groups/create").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "Group creation failed"))
                obj.getString("groupId")
            }
        }
    }

    suspend fun getGroups(userId: String): List<Triple<String, String, List<String>>> = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/groups?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext emptyList()
                val arr = JSONObject(res.body?.string().orEmpty()).optJSONArray("groups") ?: return@withContext emptyList()
                (0 until arr.length()).map { i ->
                    val o = arr.getJSONObject(i)
                    val mArr = o.optJSONArray("members") ?: JSONArray()
                    val members = (0 until mArr.length()).map { idx -> mArr.optString(idx, "") }.filter { it.isNotBlank() }
                    Triple(o.getString("id"), o.optString("name", "Group"), members)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun addGroupMember(groupId: String, userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("groupId", groupId)
                put("userId", userId.trim().lowercase())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/groups/add").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "Could not add member"))
            }
        }
    }

    suspend fun leaveGroup(groupId: String, userId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("groupId", groupId)
                put("userId", userId.trim().lowercase())
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/groups/leave").post(body).build()
            httpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "Could not leave group"))
            }
        }
    }

    suspend fun transcribeVoiceNote(url: String, mimeType: String = "audio/mp4"): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = JSONObject().apply {
                put("url", url)
                put("mimeType", mimeType)
            }.toString().toRequestBody(JSON_MEDIA)
            val req = Request.Builder().url("$BASE_URL/api/libra/transcribe").post(body).build()
            uploadHttpClient.newCall(req).execute().use { res ->
                val obj = JSONObject(res.body?.string().orEmpty())
                if (!obj.optBoolean("ok", false)) error(obj.optString("error", "Transcription failed"))
                obj.optString("text", "")
            }
        }
    }
}
