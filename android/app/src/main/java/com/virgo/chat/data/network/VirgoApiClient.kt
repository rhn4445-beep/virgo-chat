package com.virgo.chat.data.network

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

object VirgoApiClient {
    const val BASE_URL = "https://virgo-chat.onrender.com"
    const val WS_BASE_URL = "wss://virgo-chat.onrender.com"

    val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()

    data class AuthResult(val ok: Boolean, val userId: String = "", val token: String = "", val error: String = "")
    data class UploadResult(val ok: Boolean, val url: String = "", val fileName: String = "", val fileSize: Long = 0L, val error: String = "")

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
            cr.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) {
                    fileName = cursor.getString(nameIdx) ?: fileName
                }
            }
            val bytes = cr.openInputStream(uri)?.use { it.readBytes() }
                ?: return@withContext UploadResult(false, error = "Cannot read file")

            val filePart = bytes.toRequestBody(mime.toMediaType())
            val multipart = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", fileName, filePart)
                .build()

            val req = Request.Builder().url("$BASE_URL/upload").post(multipart).build()
            httpClient.newCall(req).execute().use { res ->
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

    suspend fun getProfile(userId: String): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url("$BASE_URL/api/profile?userId=${Uri.encode(userId)}").get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                JSONObject(res.body?.string().orEmpty())
            }
        } catch (_: Exception) {
            null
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
}
