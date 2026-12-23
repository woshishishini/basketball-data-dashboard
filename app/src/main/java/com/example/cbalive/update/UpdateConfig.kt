package com.example.cbalive.update

/**
 * 自动更新配置。
 *
 * 仓库地址由发布方填写。留空时完全禁用检查——不请求网络、不弹窗、不影响开赛。
 * 拿到 GitHub 仓库地址后：填 REPO_OWNER / REPO_NAME，把 ENABLED 改为 true。
 */
object UpdateConfig {
    const val REPO_OWNER = "woshishishini"
    const val REPO_NAME = "basketball-data-dashboard"
    const val ENABLED = true       // 填好地址后改 true

    val latestReleaseApi: String
        get() = if (REPO_OWNER.isBlank() || REPO_NAME.isBlank()) ""
        else "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    /** 是否处于可检查状态 */
    val ready: Boolean get() = ENABLED && latestReleaseApi.isNotBlank()
}
