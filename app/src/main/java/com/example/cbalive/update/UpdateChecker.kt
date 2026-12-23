package com.example.cbalive.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.cbalive.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/** GitHub Release 解析出的更新信息 */
data class ReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val notes: String,
    val publishedAt: String,
)

/**
 * 更新检查器（框架层）。
 * 设计原则：
 *  - 静默检查，任何失败返回 null，绝不抛错弹窗打断比赛
 *  - 只提示、只下载，安装必须用户点确认（比赛中弹安装框是灾难）
 *  - 用 versionCode 整数比较，不用 versionName 字符串
 */
object UpdateChecker {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()

    /** 静默查最新 Release；无更新/网络失败/未配置 → null */
    suspend fun checkLatest(): ReleaseInfo? = withContext(Dispatchers.IO) {
        if (!UpdateConfig.ready) return@withContext null
        try {
            val req = Request.Builder()
                .url(UpdateConfig.latestReleaseApi)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "CBA-Court-Data")
                .build()
            val obj = http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext null
                JSONObject(resp.body?.string() ?: return@withContext null)
            }
            // tag 约定：v0.3.0(3) —— 括号里是 versionCode；也可只写 v3
            val tag = obj.optString("tag_name")
            val vc = parseVersionCode(tag) ?: return@withContext null
            if (vc <= BuildConfig.VERSION_CODE) return@withContext null
            val apkUrl = obj.optJSONArray("assets")?.let { arr ->
                (0 until arr.length()).map { arr.optJSONObject(it) }
                    .firstOrNull { it?.optString("name", "")?.endsWith(".apk") == true }
                    ?.optString("browser_download_url")
            } ?: return@withContext null
            ReleaseInfo(
                versionCode = vc,
                versionName = obj.optString("name").ifBlank { tag },
                apkUrl = apkUrl,
                notes = obj.optString("body", ""),
                publishedAt = obj.optString("published_at", ""),
            )
        } catch (_: Exception) {
            null   // 现场网络不稳，失败一律静默
        }
    }

    /** 从 tag 解析 versionCode：v0.3.0(3) → 3；v3 → 3；3 → 3 */
    private fun parseVersionCode(tag: String): Int? {
        val inParen = Regex("\\((\\d+)\\)").find(tag)?.groupValues?.get(1)?.toIntOrNull()
        if (inParen != null) return inParen
        return Regex("(\\d+)").find(tag)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** 下载 APK 到 cacheDir；返回本地文件，失败返回 null */
    suspend fun download(context: Context, url: String, onProgress: (Int) -> Unit): File? =
        withContext(Dispatchers.IO) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", "CBA-Court-Data").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body ?: return@withContext null
                    val file = File(context.cacheDir, "cba-update.apk")
                    if (file.exists()) file.delete()
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(16 * 1024)
                            var n: Int
                            var done = 0L
                            while (input.read(buf).also { n = it } != -1) {
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) onProgress((done * 100 / total).toInt())
                            }
                        }
                    }
                    file
                }
            } catch (_: Exception) {
                null
            }
        }

    /** 调起系统安装器（需用户确认）。FileProvider 授权临时读权限。 */
    fun install(context: Context, apk: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", apk
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
