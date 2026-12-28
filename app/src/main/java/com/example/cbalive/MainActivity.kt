package com.example.cbalive

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.cbalive.ui.CbaApp
import com.example.cbalive.ui.CbaLightColors
import com.example.cbalive.ui.CbaShapes
import com.example.cbalive.ui.MainViewModel
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()
    private var hasResumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 浅色主题：状态栏图标用深色，避免白底白字看不清
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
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
            MaterialTheme(colorScheme = CbaLightColors, shapes = CbaShapes) {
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
