package com.virgo.chat.util

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import com.virgo.chat.data.network.VirgoApiClient
import java.io.File
import java.io.FileOutputStream

object NativeFileHelper {
    suspend fun downloadAndSaveToDevice(
        context: Context,
        fileUrl: String,
        fileName: String,
        mimeType: String = ""
    ) = withContext(Dispatchers.IO) {
        try {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Saving $fileName...", Toast.LENGTH_SHORT).show()
            }
            val req = Request.Builder().url(fileUrl).get().build()
            VirgoApiClient.httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) throw Exception("HTTP ${res.code}")
                val bytes = res.body?.bytes() ?: throw Exception("Empty response")
                val ct = res.header("Content-Type")?.split(";")?.firstOrNull()?.trim().orEmpty()
                val effectiveMime = mimeType.ifBlank { ct }.ifBlank { guessMime(fileName) }
                val savedName = saveBytes(context, bytes, fileName, effectiveMime)
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "Saved: $savedName", Toast.LENGTH_LONG).show()
                }
            }
        } catch (e: Exception) {
            withContext(Dispatchers.Main) {
                Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun guessMime(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
    }

    private fun saveBytes(context: Context, bytes: ByteArray, rawName: String, mime: String): String {
        var safeName = rawName.trim().ifBlank { "virgo_${System.currentTimeMillis()}" }
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
        if (!safeName.contains(".")) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            if (!ext.isNullOrBlank()) safeName = "$safeName.$ext"
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val (collection, relPath) = when {
                mime.startsWith("image/") -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_PICTURES}/Virgo"
                mime.startsWith("video/") -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/Virgo"
                else -> MediaStore.Downloads.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_DOWNLOADS}/Virgo"
            }
            var uri: Uri? = null
            runCatching {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                uri = context.contentResolver.insert(collection, values)
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { os -> os.write(bytes); os.flush() }
                    values.clear()
                    values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                    context.contentResolver.update(it, values, null, null)
                }
            }
            if (uri != null) return safeName

            // Fallback root Downloads
            val unique = "${System.currentTimeMillis()}_$safeName"
            val fbValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, unique)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            }
            val fbUri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, fbValues)
            if (fbUri != null) {
                context.contentResolver.openOutputStream(fbUri)?.use { os -> os.write(bytes); os.flush() }
                return unique
            }
        }

        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, safeName)
        FileOutputStream(file).use { it.write(bytes); it.flush() }
        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
        return file.name
    }

    fun downloadAndInstallApk(context: Context, apkUrl: String) {
        try {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            val dlDir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
            if (dm != null && dlDir != null) {
                val apkFile = File(dlDir, "virgo_update.apk")
                if (apkFile.exists()) apkFile.delete()
                val req = DownloadManager.Request(Uri.parse(apkUrl)).apply {
                    setTitle("Virgo Update")
                    setDescription("Downloading latest Virgo APK...")
                    setMimeType("application/vnd.android.package-archive")
                    setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    setDestinationUri(Uri.fromFile(apkFile))
                }
                val dlId = dm.enqueue(req)
                Toast.makeText(context, "Downloading Virgo update...", Toast.LENGTH_LONG).show()
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context, intent: Intent) {
                        if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != dlId) return
                        runCatching { ctx.unregisterReceiver(this) }
                        if (apkFile.exists() && apkFile.length() > 100_000) {
                            val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apkFile)
                            val install = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "application/vnd.android.package-archive")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            ctx.startActivity(install)
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
                } else {
                    context.registerReceiver(receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE))
                }
                return
            }
        } catch (_: Exception) {}
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
