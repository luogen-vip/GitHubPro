package com.luogen.ghpro.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.activity.compose.BackHandler
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.luogen.ghpro.data.Cfg

object NavBackGuard {
    var lastPopAt = 0L
}

/**
 * 安全返回：栈底不再继续弹；400ms 内连点只生效一次。
 * 快速双击返回箭头时，第二次点击若基于旧栈状态再弹一次，会把首页（栈底）也弹掉，
 * NavHost 空栈后整页白屏；这里用 canGoBack 判断 + 防抖杜绝空栈。
 */
fun NavController.popBackStackSafe() {
    val now = System.currentTimeMillis()
    if (now - NavBackGuard.lastPopAt < 400) return
    if (previousBackStackEntry != null) {
        NavBackGuard.lastPopAt = now
        popBackStack()
    }
}

// Navigation 可能已经解码一次；文件名里的 + 会被 URLDecoder 当空格，
// 含 % 的名字则会直接抛异常。这里先保护 +，失败就保留原值，避免“文件不存在”。
private fun navArgDecode(raw: String): String = try {
    java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
} catch (e: Exception) { raw }

@Composable
fun NavRoot(
    onThemeChange: () -> Unit,
    onLanguageChange: (String) -> Unit,
    // 本 Activity 自己收到的外部链接路由（不是全局总线）：
    // 放在这里逐个 Activity 消费，避免后台旧 Activity 和新 Activity 抢同一条链接。
    intentRoute: String? = null,
    intentTab: Map<String, Int> = emptyMap(),
    onIntentRouteConsumed: () -> Unit = {},
    // 路由导航失败时（比如链接里带了路由匹配不了的字符）用内置 WebView 兜底打开原始链接。
    intentFallbackUrl: String? = null,
    onIntentFallback: (String) -> Unit = {}
) {
    val nav = rememberNavController()
    // 系统返回键兜底：栈内可返回才拦截并安全弹栈；栈底交系统，直接退出 App，不留空栈。
    BackHandler(enabled = nav.previousBackStackEntry != null) { nav.popBackStackSafe() }
    val pendingRoute by DeepLinkBus.target.collectAsState()
    val pendingTab by DeepLinkBus.targetTab.collectAsState()
    LaunchedEffect(intentRoute) {
        val route = intentRoute ?: return@LaunchedEffect
        onIntentRouteConsumed()
        intentTab.forEach { (full, tab) -> UiCache.repoTab[full] = tab }
        // 通知点击/外链统一在这里跳：仓库/提交/发行版/工作流/议题/PR；不重置已有返回栈
        val ok = runCatching { nav.navigate(route) { launchSingleTop = true } }.isSuccess
        if (!ok && !intentFallbackUrl.isNullOrBlank()) onIntentFallback(intentFallbackUrl)
    }
    LaunchedEffect(pendingRoute) {
        val route = pendingRoute ?: return@LaunchedEffect
        DeepLinkBus.target.value = null
        pendingTab.forEach { (full, tab) -> UiCache.repoTab[full] = tab }
        DeepLinkBus.targetTab.value = emptyMap()
        // App 内点链接走这里（用户就在当前页面，不存在多实例抢路由的问题）
        runCatching { nav.navigate(route) { launchSingleTop = true } }
    }
    NavHost(nav, startDestination = if (Cfg.token.isNullOrBlank()) "login" else "home") {
        composable("login") {
            LoginScreen(onLoggedIn = { nav.navigate("home") { popUpTo("login") { inclusive = true } } }, onLanguageChange = onLanguageChange)
        }
        composable("home") { HomeScreen(nav) }
        composable("settings") { SettingsScreen(nav, onThemeChange, onLanguageChange) }
        composable("customtr") { CustomTranslateScreen(nav) }
        composable("search") { SearchScreen(nav) }
        composable("featured") { FeaturedScreen(nav) }
        composable("downloads") { DownloadsScreen(nav) }
        composable("favorites") { FavoritesScreen(nav) }
        composable("more") { UserMoreScreen(nav) }
        composable("subs") { SubscriptionsScreen(nav) }
        composable("more/{owner}/{repo}") { e ->
            RepoMoreScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "")
        }
        composable("notifications") { NotificationsScreen(nav) }
        composable("create") { CreateRepoScreen(nav) }
        composable("repo/{owner}/{repo}") { e ->
            RepoScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "")
        }
        composable("release/{owner}/{repo}/{id}") { e ->
            val o = e.arguments?.getString("owner") ?: ""
            val r = e.arguments?.getString("repo") ?: ""
            val id = e.arguments?.getString("id")?.toLongOrNull() ?: 0L
            if (id > 0) UiCache.pendingRelease["$o/$r"] = id
            UiCache.repoTab["$o/$r"] = 5
            RepoScreen(nav, o, r)
        }
        composable("releaseTag/{owner}/{repo}/{tag}") { e ->
            val o = e.arguments?.getString("owner") ?: ""
            val r = e.arguments?.getString("repo") ?: ""
            e.arguments?.getString("tag")?.let { UiCache.pendingReleaseTag["$o/$r"] = it }
            UiCache.repoTab["$o/$r"] = 5
            RepoScreen(nav, o, r)
        }
        composable("edit/{owner}/{repo}") { e ->
            EditRepoScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "")
        }
        // 首页的“关注者/正在关注”要直接打开对应名单；之前导航到 user/{login}/0，
        // 但这里只有 user/{login}，多出来的路径段匹配不到，点一下会直接崩溃。
        composable("user/{login}/{people}") { e ->
            UserScreen(nav,
                e.arguments?.getString("login") ?: "",
                e.arguments?.getString("people")?.toIntOrNull() ?: -1)
        }
        composable("user/{login}") { e ->
            UserScreen(nav, e.arguments?.getString("login") ?: "")
        }
        composable("issue/{owner}/{repo}/{number}") { e ->
            IssueDetailScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "",
                e.arguments?.getString("number")?.toIntOrNull() ?: 0)
        }
        composable("newissue/{owner}/{repo}") { e ->
            NewIssueScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "")
        }
        composable("newissue_pick") { NewIssuePickScreen(nav) }
        composable("pr/{owner}/{repo}/{number}") { e ->
            PullDetailScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "",
                e.arguments?.getString("number")?.toIntOrNull() ?: 0)
        }
        composable("commit/{owner}/{repo}/{sha}") { e ->
            CommitDetailScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "",
                e.arguments?.getString("sha") ?: "")
        }
        composable("run/{owner}/{repo}/{runId}") { e ->
            RunDetailScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "",
                e.arguments?.getString("runId")?.toLongOrNull() ?: 0L)
        }
        composable("discussion/{owner}/{repo}/{number}") { e ->
            DiscussionDetailScreen(nav, e.arguments?.getString("owner") ?: "", e.arguments?.getString("repo") ?: "",
                e.arguments?.getString("number")?.toIntOrNull() ?: 0)
        }
        composable(
            route = "file?owner={owner}&repo={repo}&branch={branch}&path={path}&isNew={isNew}",
            arguments = listOf(
                navArgument("path") { type = NavType.StringType; defaultValue = "" },
                navArgument("isNew") { type = NavType.StringType; defaultValue = "0" }
            )
        ) { e ->
            FileScreen(
                nav,
                e.arguments?.getString("owner") ?: "",
                e.arguments?.getString("repo") ?: "",
                navArgDecode(e.arguments?.getString("branch") ?: "main"),
                navArgDecode(e.arguments?.getString("path") ?: ""),
                (e.arguments?.getString("isNew") ?: "0") == "1"
            )
        }
    }
}
