package com.example.cbalive.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.cbalive.BuildConfig
import com.example.cbalive.update.CheckResult
import com.example.cbalive.update.UpdateChecker
import com.example.cbalive.update.UpdateConfig
import kotlinx.coroutines.launch

/**
 * 设置弹窗内的「版本与更新」区块。
 *
 * - 打开设置时自动静默检查一次最新版本，显示当前版本 / 最新版本 / 是否可更新
 * - 区分「已是最新」与「检查失败」，失败含原因
 * - 下载支持官方直连 → 镜像自动回退，也可手动点「镜像下载」跳过直连
 * - 安装必须用户点系统确认（比赛中弹安装框是灾难）
 */
@Composable
fun UpdateSection(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var result by remember { mutableStateOf<CheckResult?>(null) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }

    fun check() {
        if (!UpdateConfig.ready || checking || downloading) return
        checking = true
        scope.launch {
            result = UpdateChecker.checkLatest()
            checking = false
        }
    }

    LaunchedEffect(Unit) { check() }

    fun startDownload(urls: List<String>) {
        if (downloading) return
        downloading = true
        progress = 0
        scope.launch {
            try {
                val apk = UpdateChecker.download(context, urls) { progress = it }
                if (apk != null) {
                    val err = UpdateChecker.install(context, apk)
                    if (err == null) onClose()
                    else Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                } else {
                    val hint = UpdateChecker.lastVerifyError
                    Toast.makeText(
                        context,
                        if (hint != null) "安装包校验未通过：$hint" else "所有下载源均失败，请检查网络",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                Toast.makeText(
                    context,
                    "下载失败：${e.message ?: e.javaClass.simpleName}",
                    Toast.LENGTH_LONG,
                ).show()
            } finally {
                downloading = false
            }
        }
    }

    Column {
        HorizontalDivider(Modifier.padding(vertical = 10.dp))
        Text("版本与更新", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text("当前版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(2.dp))
        when (val r = result) {
            null -> Text(
                if (checking) "最新版本：正在检查…" else "最新版本：未检查",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            CheckResult.UpToDate -> Text(
                "最新版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · 已是最新版本",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            is CheckResult.Failed -> Text(
                "最新版本：未知 · 检查失败（${r.reason.take(60)}）",
                fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            is CheckResult.NewVersion -> {
                Text("最新版本 ${r.info.versionName} (${r.info.versionCode}) · 发现新版本，是否更新？",
                    fontSize = 12.sp, fontWeight = FontWeight.Medium)
                if (r.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(r.info.notes.take(180), fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (checking) {
            Spacer(Modifier.height(6.dp))
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        if (downloading) {
            Spacer(Modifier.height(6.dp))
            Text("下载中 $progress%", fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            LinearProgressIndicator(progress = progress / 100f, modifier = Modifier.fillMaxWidth())
        }
        Row {
            val info = (result as? CheckResult.NewVersion)?.info
            if (info != null) {
                TextButton(enabled = !downloading, onClick = { startDownload(info.apkUrls) }) {
                    Text(if (downloading) "下载中…" else "下载更新")
                }
                Spacer(Modifier.width(4.dp))
                TextButton(enabled = !downloading, onClick = { startDownload(info.apkMirrorUrls) }) {
                    Text("镜像下载")
                }
            } else {
                TextButton(enabled = !checking && !downloading, onClick = { check() }) {
                    Text(if (checking) "检查中…" else "检查更新")
                }
            }
        }
    }
}
