package com.github.xarsenn.smsrelay.data

import android.content.Context
import com.github.xarsenn.smsrelay.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** 从 GitHub Releases 检查并下载正式版 APK，供应用内一键更新。 */
object AppUpdater {
    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/xArsenn/sms-relay/releases/latest"
    private const val APK_NAME = "sms-relay-update.apk"

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    data class ReleaseInfo(
        val versionName: String,
        val apkUrl: String,
        val notes: String
    )

    /** 返回比当前版本更新的 Release；已是最新时返回 null，检查失败时抛出异常。 */
    suspend fun checkLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        val response = client.newCall(Request.Builder().url(LATEST_RELEASE_URL).build()).execute()
        if (!response.isSuccessful) {
            throw IllegalStateException("HTTP ${response.code}")
        }
        val body = response.body?.string().orEmpty()
        val json = JSONObject(body)
        val tag = json.optString("tag_name").removePrefix("v")
        if (tag.isBlank() || !isNewer(tag, BuildConfig.VERSION_NAME)) return@withContext null

        val assets = json.optJSONArray("assets")
        var apkUrl = ""
        if (assets != null) {
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = asset.optString("browser_download_url")
                    break
                }
            }
        }
        if (apkUrl.isBlank()) return@withContext null
        ReleaseInfo(versionName = tag, apkUrl = apkUrl, notes = json.optString("body").take(600))
    }

    /** 已下载的更新包位置（可能不存在）。 */
    fun downloadedFile(context: Context): File {
        val dir = context.getExternalFilesDir("update") ?: File(context.filesDir, "update")
        return File(dir, APK_NAME)
    }

    /** 下载 APK 到应用专属外部目录；onProgress 回调 0~100。 */
    suspend fun downloadApk(context: Context, url: String, onProgress: (Int) -> Unit): File =
        withContext(Dispatchers.IO) {
            val file = downloadedFile(context)
            file.parentFile?.mkdirs()
            if (file.exists()) file.delete()
            val response = client.newCall(Request.Builder().url(url).build()).execute()
            if (!response.isSuccessful) throw IllegalStateException("下载失败：HTTP ${response.code}")
            val source = response.body ?: throw IllegalStateException("下载响应为空")
            val total = source.contentLength()
            var downloaded = 0L
            var lastPercent = -1
            file.outputStream().use { out ->
                source.byteStream().use { input ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        if (total > 0) {
                            val percent = (downloaded * 100 / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                withContext(Dispatchers.Main) { onProgress(percent) }
                            }
                        }
                    }
                }
            }
            if (file.length() < 100_000L) throw IllegalStateException("下载文件异常，请重试")
            file
        }

    /** 按数字段比较版本号，例如 2.1.1 > 2.1.0、2.10.0 > 2.9.9。 */
    fun isNewer(remote: String, current: String): Boolean {
        val a = remote.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        val b = current.split(".").mapNotNull { it.filter(Char::isDigit).toIntOrNull() }
        if (a.isEmpty()) return false
        val len = maxOf(a.size, b.size)
        for (i in 0 until len) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
