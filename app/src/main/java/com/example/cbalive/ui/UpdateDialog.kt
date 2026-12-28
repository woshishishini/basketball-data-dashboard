package com.example.cbalive.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.cbalive.BuildConfig
import com.example.cbalive.update.CheckResult
import com.example.cbalive.update.ReleaseInfo
import com.example.cbalive.update.UpdateChecker
import com.example.cbalive.update.UpdateConfig
import kotlinx.coroutines.launch

/**
 * 顶栏「检查更新」入口 + 更新提示弹窗。
 *
 * - 静默检查，失败只弹 Toast 且明确区分「已是最新」与「检查失败」
 * - 检查与下载均支持官方地址 + 镜像自动回退，也可手动选「镜像下载」
 * - 下载进度展示；安装必须用户点确认（比赛中弹安装框是灾难）
 */
@Composable
fun UpdateCheckButton() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by remember { mutableStateOf<ReleaseInfo?>(null) }
    var checking by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var showDialog by remember { mutableStateOf(false) }

    fun startDownload(urls: List<String>) {
        if (downloading) return
        downloading = true
        scope.launch {
            val apk = UpdateChecker.download(context, urls) { }
            downloading = false
            showDialog = false
            if (apk != null) {
                UpdateChecker.install(context, apk)   // 调起系统安装，用户仍需确认
            } else {
                Toast.makeText(context, "所有下载源均失败，请检查网络", Toast.LENGTH_LONG).show()
            }
        }
    }

    IconButton(onClick = {
        if (!UpdateConfig.ready) {
            Toast.makeText(context, "尚未配置更新源", Toast.LENGTH_SHORT).show()
            return@IconButton
        }
        if (checking || downloading) return@IconButton
        checking = true
        scope.launch {
            when (val result = UpdateChecker.checkLatest()) {
                is CheckResult.NewVersion -> {
                    release = result.info
                    showDialog = true
                }
                CheckResult.UpToDate -> {
                    Toast.makeText(context, "已是最新版本", Toast.LENGTH_SHORT).show()
                }
                is CheckResult.Failed -> {
                    Toast.makeText(context, "检查更新失败（${result.reason.take(60)}）", Toast.LENGTH_LONG).show()
                }
            }
            checking = false
        }
    }) {
        Icon(Icons.Default.SystemUpdate, contentDescription = "检查更新")
    }

    if (showDialog && release != null) {
        val info = release!!
        AlertDialog(
            onDismissRequest = { if (!downloading) showDialog = false },
            title = { Text("发现新版本 ${info.versionName}") },
            text = {
                Column {
                    Text("当前版本 ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                    Text("新版本 ${info.versionName} (${info.versionCode})")
                    if (info.notes.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(info.notes.take(400), style = MaterialTheme.typography.bodySmall)
                    }
                    if (downloading) {
                        Spacer(Modifier.height(12.dp))
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    } else {
                        Spacer(Modifier.height(4.dp))
                        TextButton(onClick = {
                            startDownload(info.apkMirrorUrls)  // 跳过 GitHub 直连，直接走镜像
                        }) { Text("使用镜像下载", style = MaterialTheme.typography.labelMedium) }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !downloading, onClick = {
                    startDownload(info.apkUrls)     // 直连优先，失败自动切镜像
                }) { Text(if (downloading) "下载中…" else "下载更新") }
            },
            dismissButton = {
                TextButton(enabled = !downloading, onClick = { showDialog = false }) { Text("稍后") }
            },
        )
    }
}
