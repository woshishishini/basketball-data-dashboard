package com.example.cbalive.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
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
    val apkUrls: List<String>,
    val apkMirrorUrls: List<String>,
    val notes: String,
    val publishedAt: String,
)

/** 更新检查结果：区分「已是最新」与「检查失败」，避免网络失败误报已是最新版本 */
sealed class CheckResult {
    data class NewVersion(val info: ReleaseInfo) : CheckResult()
    object UpToDate : CheckResult()
    data class Failed(val reason: String) : CheckResult()
}

/**
 * 更新检查器（框架层）。
 * 设计原则：
 *  - 静默检查，网络失败返回 CheckResult.Failed，不弹窗打断比赛
 *  - 官方 API / 下载直连失败时，按序自动回退到实测可用的镜像
 *  - 只提示、只下载，安装必须用户点确认（比赛中弹安装框是灾难）
 *  - 用 versionCode 整数比较，不用 versionName 字符串
 */
object UpdateChecker {
    private const val TAG = "CBA_UPDATE"
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /** 静默查最新 Release：官方 API → 镜像 API 依次尝试 */
    suspend fun checkLatest(): CheckResult = withContext(Dispatchers.IO) {
        if (!UpdateConfig.ready) return@withContext CheckResult.Failed("尚未配置更新源")
        val urls = listOf(UpdateConfig.latestReleaseApi) + UpdateConfig.apiMirrors
        var lastError = "未知错误"
        for (url in urls) {
            try {
                val req = Request.Builder()
                    .url(url)
                    .header("Accept", "application/vnd.github+json")
                    .header("User-Agent", "BasketballDataDashboard")
                    .build()
                val obj = http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        lastError = "HTTP ${resp.code}"
                        Log.w(TAG, "check fail $url -> $lastError")
                        return@use null
                    }
                    JSONObject(resp.body?.string() ?: "{}")
                } ?: continue
                val tag = obj.optString("tag_name")
                val vc = parseVersionCode(tag)
                if (vc == null) {
                    lastError = "无法解析版本号 $tag"
                    continue
                }
                Log.d(TAG, "check ok $url -> tag=$tag vc=$vc current=${BuildConfig.VERSION_CODE}")
                if (vc <= BuildConfig.VERSION_CODE) return@withContext CheckResult.UpToDate
                val apkUrl = obj.optJSONArray("assets")?.let { arr ->
                    (0 until arr.length()).map { arr.optJSONObject(it) }
                        .firstOrNull { it?.optString("name", "")?.endsWith(".apk") == true }
                        ?.optString("browser_download_url")
                }?.takeIf { it.isNotBlank() }
                if (apkUrl == null) {
                    lastError = "Release 缺少 APK 资产"
                    continue
                }
                val mirrors = UpdateConfig.apkMirrorPrefixes.map { it + apkUrl }
                return@withContext CheckResult.NewVersion(
                    ReleaseInfo(
                        versionCode = vc,
                        versionName = obj.optString("name").ifBlank { tag },
                        apkUrl = apkUrl,
                        apkUrls = listOf(apkUrl) + mirrors,
                        apkMirrorUrls = mirrors,
                        notes = obj.optString("body", ""),
                        publishedAt = obj.optString("published_at", ""),
                    )
                )
            } catch (e: Exception) {
                lastError = e.javaClass.simpleName + ": " + (e.message ?: "")
                Log.w(TAG, "check fail $url -> $lastError")
            }
        }
        return@withContext CheckResult.Failed("直连与镜像均失败：$lastError")
    }

    /** 从 tag 解析 versionCode：v0.4.0(4) → 4；v3 → 3；3 → 3 */
    private fun parseVersionCode(tag: String): Int? {
        val inParen = Regex("\\((\\d+)\\)").find(tag)?.groupValues?.get(1)?.toIntOrNull()
        if (inParen != null) return inParen
        return Regex("(\\d+)").find(tag)?.groupValues?.get(1)?.toIntOrNull()
    }

    /** 下载 APK 到 cacheDir；按给定顺序尝试每个源，全部失败返回 null */
    suspend fun download(
        context: Context,
        urls: List<String>,
        onProgress: (Int) -> Unit,
    ): File? = withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "cba-update.apk")
        for (url in urls) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", "BasketballDataDashboard").build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) {
                        Log.w(TAG, "download fail $url -> HTTP ${resp.code}")
                        return@use
                    }
                    val body = resp.body ?: return@use
                    if (file.exists()) file.delete()
                    val total = body.contentLength()
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buf = ByteArray(32 * 1024)
                            var n: Int
                            var done = 0L
                            while (input.read(buf).also { n = it } != -1) {
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) onProgress((done * 100 / total).toInt())
                            }
                        }
                    }
                    // 防止镜像返回 HTML 提示页却带 200
                    if (file.length() < 1_000_000L) {
                        Log.w(TAG, "download reject $url -> size=${file.length()}")
                        file.delete()
                        return@use
                    }
                    Log.d(TAG, "download ok $url -> ${file.length()} bytes")
                    return@withContext file
                }
            } catch (e: Exception) {
                Log.w(TAG, "download fail $url -> ${e.javaClass.simpleName}: ${e.message}")
                if (file.exists()) file.delete()
            }
        }
        null
    }

    /** 单 URL 下载（兼容旧调用） */
    suspend fun download(context: Context, url: String, onProgress: (Int) -> Unit): File? =
        download(context, listOf(url), onProgress)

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
