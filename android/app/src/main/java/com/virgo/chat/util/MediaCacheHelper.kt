package com.virgo.chat.util

import android.content.Context
import com.virgo.chat.data.local.VirgoDatabase
import com.virgo.chat.data.network.VirgoApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object MediaCacheHelper {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun mediaDir(context: Context): File {
        return File(context.filesDir, "media").apply { if (!exists()) mkdirs() }
    }

    fun resolveSource(localPath: String, remoteUrl: String): Any {
        if (localPath.isNotBlank()) {
            val f = File(localPath)
            if (f.exists() && f.length() > 0L) return f
        }
        return if (remoteUrl.startsWith("/")) "${VirgoApiClient.BASE_URL}$remoteUrl" else remoteUrl
    }

    suspend fun cacheMediaLocally(
        context: Context,
        db: VirgoDatabase,
        msgId: String,
        rawUrl: String,
        fileName: String?
    ): String? = withContext(Dispatchers.IO) {
        try {
            if (rawUrl.isBlank()) return@withContext null
            val fullUrl = if (rawUrl.startsWith("/")) "${VirgoApiClient.BASE_URL}$rawUrl" else rawUrl
            if (!fullUrl.startsWith("http://") && !fullUrl.startsWith("https://")) return@withContext null

            val extFromUrl = fullUrl.substringAfterLast('/', "").substringBefore('?').substringAfterLast('.', "")
            val safeName = (fileName?.takeIf { it.isNotBlank() } ?: "media_${msgId.take(12)}.${extFromUrl.ifBlank { "bin" }}")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
            val dest = File(mediaDir(context), "${msgId.replace(Regex("[^A-Za-z0-9_-]"), "_")}_$safeName")
            if (dest.exists() && dest.length() > 0L) {
                db.messageDao().updateLocalPath(msgId, dest.absolutePath)
                return@withContext dest.absolutePath
            }

            val req = Request.Builder().url(fullUrl).get().build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext null
                val body = res.body ?: return@withContext null
                val tmp = File(mediaDir(context), "${dest.name}.tmp")
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16384)
                        var read: Int
                        while (input.read(buf).also { read = it } != -1) {
                            output.write(buf, 0, read)
                        }
                    }
                }
                if (tmp.length() > 0L) {
                    if (dest.exists()) dest.delete()
                    tmp.renameTo(dest)
                    db.messageDao().updateLocalPath(msgId, dest.absolutePath)
                    dest.absolutePath
                } else {
                    tmp.delete()
                    null
                }
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun getMediaCacheBytes(context: Context): Long {
        fun dirSize(dir: File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }
        return dirSize(mediaDir(context)) + dirSize(context.cacheDir)
    }

    suspend fun clearMediaCache(context: Context, db: VirgoDatabase) = withContext(Dispatchers.IO) {
        runCatching {
            mediaDir(context).listFiles()?.forEach { it.deleteRecursively() }
        }
        runCatching {
            context.cacheDir.listFiles()?.forEach { it.deleteRecursively() }
        }
        runCatching {
            db.messageDao().clearAllLocalPaths()
        }
    }
}
