package com.example.cbalive.update

/**
 * 自动更新配置。
 *
 * 仓库地址由发布方填写。留空时完全禁用检查——不请求网络、不弹窗、不影响开赛。
 * 国内网络可能无法直连 GitHub，故同时配置 API / APK 镜像，按序自动回退。
 */
object UpdateConfig {
    const val REPO_OWNER = "woshishishini"
    const val REPO_NAME = "basketball-data-dashboard"
    const val ENABLED = true

    private val releaseApiPath: String
        get() = "repos/$REPO_OWNER/$REPO_NAME/releases/latest"

    val latestReleaseApi: String
        get() = if (REPO_OWNER.isBlank() || REPO_NAME.isBlank()) ""
        else "https://api.github.com/$releaseApiPath"

    /** 检查更新的备用 API 镜像（直连失败时依次尝试，实测返回与官方 API 一致的 JSON） */
    val apiMirrors: List<String>
        get() = if (!ready) emptyList() else listOf(
            "https://gh-proxy.com/https://api.github.com/$releaseApiPath",
            "https://cdn.gh-proxy.com/https://api.github.com/$releaseApiPath",
        )

    /** APK 下载镜像前缀，拼在官方 browser_download_url 之后 */
    val apkMirrorPrefixes: List<String> = listOf(
        "https://gh-proxy.com/",
        "https://ghproxy.net/",
        "https://cdn.gh-proxy.com/",
    )

    /** 是否处于可检查状态 */
    val ready: Boolean get() = ENABLED && latestReleaseApi.isNotBlank()
}
