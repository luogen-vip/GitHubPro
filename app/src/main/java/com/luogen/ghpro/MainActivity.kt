package com.luogen.ghpro

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Environment
import java.io.File
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.AppLocales
import com.luogen.ghpro.ui.Res
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.UserStatus
import com.luogen.ghpro.sync.WatchService
import com.luogen.ghpro.ui.GHTheme
import com.luogen.ghpro.ui.NavRoot
import com.luogen.ghpro.ui.FilePreviewDialog
import com.luogen.ghpro.ui.PreviewBus
import com.luogen.ghpro.ui.NetworkPromptHost
import com.luogen.ghpro.ui.LocaleCompat
import com.luogen.ghpro.data.NetworkTools
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.luogen.ghpro.data.NetPrompts
import com.luogen.ghpro.download.Downloader
import com.luogen.ghpro.sync.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }
    private val statusScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var statusJob: Job? = null
    private var browseNetworkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastBrowseKind: NetworkTools.Kind? = null

    // 外链路由不放进全局总线：点链接时系统可能新开一个 Activity 实例，
    // 旧实例在后台也会消费总线，结果新实例只剩首页。改为每个 Activity 自己持有并消费。
    private var ownRoute by mutableStateOf<String?>(null)
    private var ownTab by mutableStateOf<Map<String, Int>>(emptyMap())
    private var ownFallbackUrl by mutableStateOf<String?>(null)

    private fun openOwnRoute(route: String?, repoTab: Pair<String, Int>? = null, fallbackUrl: String? = null) {
        if (route.isNullOrBlank()) return
        if (repoTab != null) ownTab = mapOf(repoTab) else ownTab = emptyMap()
        ownFallbackUrl = fallbackUrl
        ownRoute = route
    }

    private fun openRouteFromRepo(repo: String?): String? {
        if (!repo.isNullOrBlank()) return "repo/${repo.trim('/')}"
        return null
    }

    private fun routeFromUrl(url: String?): String? {
        val u = url ?: return null
        // 先按 URI 解析 host 做白名单精确比对，避免 evil-notgithub.com 这类子串命中。
        val uri = runCatching { java.net.URI(u) }.getOrNull()
        val host = uri?.host?.lowercase()
        if (host == null || host !in setOf("github.com", "www.github.com")) return null
        val run = Regex("github\\.com/([^/]+)/([^/]+)/actions/runs/(\\d+)").find(u)
        if (run != null) {
            val (o, r, id) = run.destructured
            return "run/$o/$r/$id"
        }
        val commit = Regex("github\\.com/([^/]+)/([^/]+)/commit/([0-9a-fA-F]+)").find(u)
        if (commit != null) {
            val (o, r, sha) = commit.destructured
            return "commit/$o/$r/$sha"
        }
        val release = Regex("github\\.com/([^/]+)/([^/]+)/releases/tag/([^/?#]+)").find(u)
        if (release != null) {
            val (o, r, tag) = release.destructured
            return "releaseTag/$o/$r/$tag"
        }
        val issue = Regex("github\\.com/([^/]+)/([^/]+)/(issues|pull)/(\\d+)").find(u)
        if (issue != null) {
            val (o, r, kind, n) = issue.destructured
            return "${if (kind == "issues") "issue" else "pr"}/$o/$r/$n"
        }
        return null
    }

    /** open_file 只允许指向本 App 内部下载目录或公开 Downloads/GitHubPro 目录，防止越权预览其它文件。 */
    private fun isInsideAllowedDownloadDir(f: File): Boolean {
        return runCatching {
            val allowed = listOf(
                File(getExternalFilesDir(null) ?: filesDir, "downloads").canonicalPath,
                File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "GitHubPro").canonicalPath
            )
            val p = f.canonicalPath
            allowed.any { p == it || p.startsWith("$it/") }
        }.getOrDefault(false)
    }

    private fun registerBrowseNetworkCallback() {
        unregisterBrowseNetworkCallback()
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val info = NetworkTools.info(this@MainActivity, true)
                if (info.kind == NetworkTools.Kind.CELLULAR && lastBrowseKind != NetworkTools.Kind.CELLULAR) {
                    NetPrompts.showBrowse()
                }
                lastBrowseKind = info.kind
            }

            override fun onLost(network: Network) {
                lastBrowseKind = null
            }
        }
        browseNetworkCallback = cb
        runCatching { cm.registerDefaultNetworkCallback(cb) }
    }

    private fun unregisterBrowseNetworkCallback() {
        browseNetworkCallback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        }
        browseNetworkCallback = null
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        // 其它 App 通过系统分享面板发来一段文本/链接：取出其中的第一个 http(s) 链接，
        // GitHub 能识别的跳原生页，其余的用内置 WebView 打开。
        if (intent.action == Intent.ACTION_SEND && intent.type?.startsWith("text/") == true) {
            val shared = intent.getStringExtra(Intent.EXTRA_TEXT)
            val link = firstHttpUrl(shared)
            intent.removeExtra(Intent.EXTRA_TEXT)
            if (!link.isNullOrBlank()) handleExternalLink(link)
            return
        }
        val file = intent.getStringExtra("open_file")
        if (!file.isNullOrBlank()) {
            val f = File(file)
            // 只允许预览本 App 下载目录内的文件，拒绝 Intent 附带的任意绝对路径。
            if (!isInsideAllowedDownloadDir(f)) {
                intent.removeExtra("open_file")
                return
            }
            val opened = PreviewBus.open(this, f)
            if (!opened) {
                Notifier.clearDownload(this, f.name)
                android.widget.Toast.makeText(this, Res.t(R.string.open_failed_deleted), android.widget.Toast.LENGTH_LONG).show()
            }
            intent.removeExtra("open_file")
            return
        }
        val dlUrl = intent.getStringExtra("notif_download_url")
        if (!dlUrl.isNullOrBlank()) {
            val name = intent.getStringExtra("notif_download_name")?.takeIf { it.isNotBlank() } ?: "download.bin"
            val repo = intent.getStringExtra("notif_download_repo")
            val release = intent.getStringExtra("notif_download_release")
            Downloader.startDownload(
                this, dlUrl, name, Cfg.token, useMirror = true,
                source = Res.t(R.string.csv_952b99cf2e), repo = repo, release = release
            )
            openOwnRoute("downloads")
            android.widget.Toast.makeText(this, Res.t(R.string.download_started, name), android.widget.Toast.LENGTH_SHORT).show()
            intent.removeExtra("notif_download_url")
            intent.removeExtra("notif_download_name")
            intent.removeExtra("notif_download_repo")
            intent.removeExtra("notif_download_release")
            return
        }
        val explicit = intent.getStringExtra("open_route")
        val route = when {
            !explicit.isNullOrBlank() -> explicit
            else -> routeFromUrl(intent.getStringExtra("open_url"))
                ?: openRouteFromRepo(intent.getStringExtra("open_repo"))
        }
        if (!route.isNullOrBlank()) {
            openOwnRoute(route)
        } else {
            // 外部应用 / 浏览器选择本 App 打开 GitHub 链接：解析深链后跳对应页面或入下载队列
            val dataUri = intent.data?.toString()
            if (!dataUri.isNullOrBlank()) {
                intent.data = null
                handleExternalLink(dataUri)
            }
        }
        intent.removeExtra("open_route")
        intent.removeExtra("open_url")
        intent.removeExtra("open_repo")
    }

    private fun firstHttpUrl(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val m = Regex("https?://[^\\s\"'<>（）()\\[\\]{}，。；、]+").find(text) ?: return null
        return m.value.trimEnd('.', ',', ';', ')', ']', '}', '，', '。', '、')
    }

    private fun handleExternalLink(url: String) {
        val isHttp = url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
        when (val out = com.luogen.ghpro.ui.DeepLinkResolver.resolve(url)) {
            is com.luogen.ghpro.ui.DeepLinkOutcome.Route ->
                openOwnRoute(out.route, out.repoTab, url)
            is com.luogen.ghpro.ui.DeepLinkOutcome.Download -> {
                Downloader.startDownload(
                    this, out.url, out.name, Cfg.token, useMirror = true,
                    source = Res.t(R.string.deep_link_source)
                )
                openOwnRoute("downloads")
                android.widget.Toast.makeText(this, Res.t(R.string.download_started, out.name), android.widget.Toast.LENGTH_SHORT).show()
            }
            is com.luogen.ghpro.ui.DeepLinkOutcome.Unsupported -> {
                // App 内没有对应的原生页面（含 GitHub 站点级页面和非 GitHub 域名）：用内置 WebView 直接打开。
                if (isHttp) WebViewActivity.open(this, url)
                else if (out.reason != null) {
                    android.widget.Toast.makeText(this, Res.t(R.string.deep_link_unsupported), android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** 动态桌面快捷方式：常用页面 + 最近仓库 + 账号入口；静态条目在 res/xml/shortcuts.xml，双保险。 */
    private fun registerDynamicShortcuts() {
        runCatching {
            val list = mutableListOf<ShortcutInfoCompat>()
            fun entry(id: String, label: String, route: String, iconRes: Int) {
                val intent = Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    putExtra("open_route", route)
                }
                list.add(ShortcutInfoCompat.Builder(this, id)
                    .setShortLabel(label)
                    .setIcon(IconCompat.createWithResource(this, iconRes))
                    .setIntent(intent).build())
            }
            entry("search", Res.t(R.string.shortcut_search), "search", R.drawable.ic_shortcut_search)
            entry("create", Res.t(R.string.shortcut_create), "create", R.drawable.ic_shortcut_create)
            entry("newissue", Res.t(R.string.shortcut_newissue), "newissue_pick", R.drawable.ic_shortcut_newissue)
            entry("notifications", Res.t(R.string.shortcut_notifications), "notifications", R.drawable.ic_shortcut_notifications)
            entry("downloads", Res.t(R.string.shortcut_downloads), "downloads", R.drawable.ic_shortcut_downloads)
            Cfg.recentRepos.take(3).forEachIndexed { i, full ->
                val intent = Intent(this, MainActivity::class.java).apply {
                    action = Intent.ACTION_MAIN
                    addCategory(Intent.CATEGORY_LAUNCHER)
                    putExtra("open_repo", full)
                }
                list.add(ShortcutInfoCompat.Builder(this, "recent_$i")
                    .setShortLabel(full.substringAfter("/").take(10))
                    .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
                    .setIntent(intent).build())
            }
            val accLabel = if (Cfg.accounts.size > 1)
                Res.t(R.string.shortcut_switch_account) else Res.t(R.string.shortcut_add_account)
            entry("account", accLabel, "settings", R.drawable.ic_shortcut_account)
            ShortcutManagerCompat.removeAllDynamicShortcuts(this)
            ShortcutManagerCompat.addDynamicShortcuts(this, list)
        }
    }

    override fun onStart() {
        super.onStart()
        registerDynamicShortcuts()
        if (Cfg.watchEnabled && !Cfg.token.isNullOrBlank()) WatchService.start(this)
        registerBrowseNetworkCallback()
        if (Cfg.mobileBrowseWarn && NetworkTools.info(this, true).kind == NetworkTools.Kind.CELLULAR) {
            NetPrompts.showBrowse()
        }
        // 只要 App 在前台就轻量轮询“我的状态”：外部 GitHub 改/清除后，首页和设置最多约 2 秒内同步。
        statusJob?.cancel()
        statusJob = statusScope.launch {
            while (isActive) {
                if (!Cfg.token.isNullOrBlank()) {
                    runCatching { Api.myStatus() }.onSuccess { fresh ->
                        val current = UserStatus(
                            Cfg.statusEmoji, Cfg.statusMessage, Cfg.statusBusy, Cfg.statusExpiresAt,
                            Cfg.statusOrgId, Cfg.statusOrgLogin, Cfg.statusOrgName
                        )
                        if (fresh != current) {
                            Cfg.saveStatus(fresh)
                            Bus.statusChanged()
                        }
                    }
                }
                delay(2_000L)
            }
        }
    }

    override fun onStop() {
        statusJob?.cancel()
        statusJob = null
        unregisterBrowseNetworkCallback()
        super.onStop()
    }

    override fun onDestroy() {
        statusJob?.cancel()
        statusScope.cancel()
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun attachBaseContext(base: Context) {
        Cfg.init(base)
        super.attachBaseContext(LocaleCompat.wrap(base, AppLocales.resolvedCode(base)))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIntent(intent)
        registerDynamicShortcuts()
        if (Build.VERSION.SDK_INT >= 33) {
            try { notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS) } catch (e: Exception) { }
        }
        setContent {
            var themeMode by remember { mutableStateOf(Cfg.themeMode) }
            val dark = when (themeMode) { 1 -> true; 2 -> false; else -> androidx.compose.foundation.isSystemInDarkTheme() }
            LaunchedEffect(dark) {
                androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            fun applyLanguage(code: String) {
                Cfg.language = code
                val translateCode = AppLocales.translateCodeFor(code)
                if (Cfg.translateAuto && translateCode != null) Cfg.translateTarget = translateCode
                Notifier.refreshServiceNotification(this@MainActivity)
                // 先让语言选择弹窗完成关闭，再在下一帧重建界面，避免重建打断弹窗退场动画。
                window.decorView.post { recreate() }
            }
            GHTheme(themeMode) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) {
                        LaunchedEffect(Unit) {
                            if (Cfg.mobileBrowseWarn) {
                                val info = NetworkTools.info(this@MainActivity)
                                if (info.kind == NetworkTools.Kind.CELLULAR) NetPrompts.showBrowse()
                            }
                        }
                        NavRoot(
                            onThemeChange = { themeMode = Cfg.themeMode },
                            onLanguageChange = ::applyLanguage,
                            intentRoute = ownRoute,
                            intentTab = ownTab,
                            intentFallbackUrl = ownFallbackUrl,
                            onIntentRouteConsumed = { ownRoute = null; ownTab = emptyMap(); ownFallbackUrl = null },
                            onIntentFallback = { url -> WebViewActivity.open(this@MainActivity, url) }
                        )
                        val preview by PreviewBus.target.collectAsState()
                        preview?.let { file ->
                            FilePreviewDialog(file) { PreviewBus.target.value = null }
                        }
                        NetworkPromptHost(onCancelDownload = { name -> Downloader.cancelDownload(name) })
                    }
                }
            }
        }
    }
}
