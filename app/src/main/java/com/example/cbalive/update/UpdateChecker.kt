package com.example.cbalive.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.example.cbalive.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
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

    /** 从 tag 解析 versionCode：v0.4.0(4) → 4；v3 → 3；3 → 3；纯 v0.4.0 无括号序号时返回 null（不把 0 当 versionCode） */
    private fun parseVersionCode(tag: String): Int? {
        val t = tag.trim()
        val inParen = Regex("\\((\\d+)\\)").find(t)?.groupValues?.get(1)?.toIntOrNull()
        if (inParen != null && inParen > 0) return inParen
        return Regex("^v?(\\d+)$").find(t)?.groupValues?.get(1)?.toIntOrNull()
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
                    // 校验包名与签名证书与当前已安装应用一致，防止镜像篡改/错包
                    val reject = verifyApk(context, file)
                    if (reject != null) {
                        Log.w(TAG, "download verify reject $url -> $reject")
                        file.delete()
                        lastVerifyError = reject
                        return@use
                    }
                    lastVerifyError = null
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

    @Volatile
    var lastVerifyError: String? = null
        private set

    private fun signerDigests(pm: PackageManager, pkg: String, archive: android.content.pm.PackageInfo?): List<String> {
        val info = archive ?: pm.getPackageInfo(pkg, signingFlags())
        val certs: List<android.content.pm.Signature> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.toList() ?: emptyList()
        } else {
            @Suppress("DEPRECATION")
            (info.signatures?.toList() ?: emptyList())
        }
        val md = MessageDigest.getInstance("SHA-256")
        return certs.map { cert ->
            md.digest(cert.toByteArray()).joinToString("") { b -> "%02x".format(b) }
        }.sorted()
    }

    private fun signingFlags(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            PackageManager.GET_SIGNING_CERTIFICATES
        else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }

    /** 校验下载 APK：包名一致 + 签名证书 SHA-256 与已安装版本一致；返回 null 表示通过 */
    private fun verifyApk(context: Context, file: File): String? {
        return try {
            val pm = context.packageManager
            val archive = pm.getPackageArchiveInfo(file.absolutePath, signingFlags())
                ?: return "文件不是有效的 APK 安装包"
            if (archive.packageName != context.packageName) {
                return "安装包包名不符（${archive.packageName}）"
            }
            val local = signerDigests(pm, context.packageName, null)
            val remote = signerDigests(pm, context.packageName, archive)
            if (local.isEmpty() || remote.isEmpty() || local != remote) {
                "签名证书与当前安装版本不一致，已拦截"
            } else null
        } catch (e: Exception) {
            "APK 校验失败：${e.javaClass.simpleName}"
        }
    }

    /** 单 URL 下载（兼容旧调用） */
    suspend fun download(context: Context, url: String, onProgress: (Int) -> Unit): File? =
        download(context, listOf(url), onProgress)

    /**
     * 调起系统安装器（需用户确认）。FileProvider 授权临时读权限。
     * 返回 null = 已正常调起安装器；返回非 null = 未能调起（含未授权/异常），message 供 UI Toast 提示。
     */
    fun install(context: Context, apk: File): String? {
        if (!apk.exists()) return "安装包不存在，请重新下载"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            return try {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}"),
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(permIntent)
                "请先允许「CBA赛场数据」安装未知来源应用，授权后返回重新下载安装"
            } catch (e: Exception) {
                "未授权安装未知来源应用，请到系统设置中手动开启"
            }
        }
        return try {
            val uri: Uri = FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            null
        } catch (e: Exception) {
            Log.w(TAG, "install launch fail: ${e.message}")
            "无法打开系统安装器：${e.javaClass.simpleName}"
        }
    }
}
