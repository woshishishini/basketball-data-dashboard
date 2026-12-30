package com.example.cbalive

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.material3.Surface
import androidx.core.view.WindowCompat
import android.graphics.drawable.ColorDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import com.example.cbalive.ui.CbaApp
import com.example.cbalive.ui.CbaDarkColors
import com.example.cbalive.ui.CbaLightColors
import com.example.cbalive.ui.CbaShapes
import com.example.cbalive.ui.MainViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var hasResumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 队徽与赛前上场球员头像走磁盘缓存，避免首页下拉刷新重复下载
        Coil.setImageLoader(
            ImageLoader.Builder(this)
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("coil_images"))
                        .maxSizeBytes(30L * 1024 * 1024)
                        .build()
                }
                .build()
        )

        // 设置里的「屏幕常亮」开关：跟随持久化状态实时生效
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.keepScreenOn.collect { enabled ->
                    if (enabled) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }
        setContent {
            val mode by vm.themeMode.collectAsState()
            val darkTheme = when (mode) {
                "dark" -> true
                "light" -> false
                else -> isSystemInDarkTheme()
            }
            LaunchedEffect(darkTheme) {
                val controller = WindowCompat.getInsetsController(window, window.decorView)
                controller.isAppearanceLightStatusBars = !darkTheme
                controller.isAppearanceLightNavigationBars = !darkTheme
                window.setBackgroundDrawable(
                    ColorDrawable(if (darkTheme) android.graphics.Color.parseColor("#0B0C10") else android.graphics.Color.parseColor("#F5F6FA"))
                )
            }
            MaterialTheme(colorScheme = if (darkTheme) CbaDarkColors else CbaLightColors, shapes = CbaShapes) {
                Surface(color = MaterialTheme.colorScheme.background) {
                    CbaApp(vm)
                }
            }
        }
    }

    /** 从后台/锁屏回前台立即刷新当前页，不等下一轮轮询（首次启动由 LaunchedEffect 负责） */
    override fun onResume() {
        super.onResume()
        if (hasResumed) vm.onResumeRefresh()
        hasResumed = true
    }
}
