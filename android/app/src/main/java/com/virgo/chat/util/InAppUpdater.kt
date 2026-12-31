package com.virgo.chat.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import com.virgo.chat.data.network.VirgoApiClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

object InAppUpdater {
    private const val UPDATE_APK_NAME = "virgo_update.apk"

    fun getInstalledVersion(context: Context): String {
        val v = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "3.38.2"
        return if (v.startsWith("v")) v else "v$v"
    }

    fun isNewerVersion(serverVer: String, installedVer: String): Boolean {
        val sParts = serverVer.trim().removePrefix("v").split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        val iParts = installedVer.trim().removePrefix("v").split(".").map { it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }
        for (idx in 0 until maxOf(sParts.size, iParts.size)) {
            val s = sParts.getOrElse(idx) { 0 }
            val i = iParts.getOrElse(idx) { 0 }
            if (s > i) return true
            if (s < i) return false
        }
        return false
    }

    fun cleanupOldUpdateApk(context: Context) {
        runCatching {
            val f = File(context.cacheDir, UPDATE_APK_NAME)
            if (f.exists()) {
                f.delete()
            }
        }
    }

    suspend fun downloadAndInstallApk(
        context: Context,
        onProgress: (Int) -> Unit,
        onDone: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    "Allow 'Install unknown apps' for Virgo, then tap Update again",
                    Toast.LENGTH_LONG
                ).show()
                runCatching {
                    val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                onDone()
            }
            return
        }

        val apkFile = File(context.cacheDir, UPDATE_APK_NAME)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val urls = listOf(
                    "https://raw.githubusercontent.com/rhn4445-beep/virgo-chat/main/virgo.apk",
                    "${VirgoApiClient.BASE_URL}/virgo.apk"
                )
                val dlClient = okhttp3.OkHttpClient.Builder()
                    .connectTimeout(20, TimeUnit.SECONDS)
                    .readTimeout(120, TimeUnit.SECONDS)
                    .build()
                val mainHandler = Handler(Looper.getMainLooper())
                var lastErr = "Download failed"
                var downloadedOk = false
                for (url in urls) {
                    if (apkFile.exists()) apkFile.delete()
                    val req = Request.Builder()
                        .url(url)
                        .header("Cache-Control", "no-cache")
                        .get()
                        .build()
                    val attempt = runCatching {
                        dlClient.newCall(req).execute().use { res ->
                            if (!res.isSuccessful) {
                                error("Download failed (HTTP ${res.code})")
                            }
                            val body = res.body ?: error("Empty download response")
                            val total = body.contentLength()
                            var downloaded = 0L
                            var lastPct = -1

                            body.byteStream().use { input ->
                                BufferedOutputStream(FileOutputStream(apkFile), 64 * 1024).use { output ->
                                    val buf = ByteArray(64 * 1024)
                                    while (true) {
                                        val read = input.read(buf)
                                        if (read == -1) break
                                        output.write(buf, 0, read)
                                        downloaded += read
                                        if (total > 0) {
                                            val pct = ((downloaded * 100L) / total).toInt().coerceIn(0, 100)
                                            if (pct != lastPct) {
                                                lastPct = pct
                                                mainHandler.post { onProgress(pct) }
                                            }
                                        }
                                    }
                                    output.flush()
                                }
                            }
                        }
                        if (!apkFile.exists() || apkFile.length() < 1_000_000L) {
                            if (apkFile.exists()) apkFile.delete()
                            error("Downloaded APK is incomplete")
                        }
                    }
                    if (attempt.isSuccess) {
                        downloadedOk = true
                        break
                    } else {
                        lastErr = attempt.exceptionOrNull()?.message ?: lastErr
                    }
                }
                if (!downloadedOk) error(lastErr)
                apkFile
            }
        }

        withContext(Dispatchers.Main) {
            result.onSuccess { file ->
                onDone()
                runCatching {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file
                    )
                    val installIntent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(installIntent)
                }.onFailure { err ->
                    onError(err.message ?: "Could not open installer")
                }
            }.onFailure { err ->
                onDone()
                onError(err.message ?: "Update download failed")
            }
        }
    }
}
