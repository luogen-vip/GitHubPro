package com.luogen.ghpro.ui

import com.luogen.ghpro.data.Api
import kotlinx.coroutines.flow.MutableStateFlow

/** 通知点击 / 外部链接统一入口：MainActivity 写入目标路由，NavRoot 负责真正跳转。 */
object DeepLinkBus {
    val target = MutableStateFlow<String?>(null)
    /** 打开仓库前可预选的标签页（见 Repo.kt 的 tab 索引）。 */
    val targetTab = MutableStateFlow<Map<String, Int>>(emptyMap())

    fun open(route: String?, repoTab: Pair<String, Int>? = null) {
        if (route.isNullOrBlank()) return
        target.value = route
        if (repoTab != null) targetTab.value = mapOf(repoTab)
    }
}

/** 深链解析结果：站内路由 / 直接入下载队列 / 暂不支持。 */
sealed class DeepLinkOutcome {
    /** 站内页面路由；repoTab 非空时先预选仓库标签页。 */
    data class Route(val route: String, val repoTab: Pair<String, Int>? = null) : DeepLinkOutcome()
    /** 附件 / 源码包直链，直接加入下载队列。 */
    data class Download(val url: String, val name: String) : DeepLinkOutcome()
    /** 非 GitHub 链接或当前版本暂不支持的类型。 */
    data class Unsupported(val reason: String?) : DeepLinkOutcome()
}

object DeepLinkResolver {
    private val githubHosts = setOf(
        "github.com", "www.github.com", "api.github.com",
        "raw.githubusercontent.com", "codeload.github.com",
        "objects.githubusercontent.com", "gist.github.com"
    )

    // Repo.kt 标签页索引
    private const val TAB_CODE = 1
    private const val TAB_ISSUES = 2
    private const val TAB_PULLS = 3
    private const val TAB_WORKFLOWS = 4
    private const val TAB_RELEASES = 5
    private const val TAB_COMMITS = 6
    private const val TAB_DISCUSSIONS = 7

    /** GitHub 站点自己的单段页面，不能按“用户名”处理。 */
    private val SITE_ROOTS = setOf(
        "notifications", "settings", "explore", "marketplace", "topics", "sponsors",
        "login", "logout", "join", "signup", "features", "about", "pricing", "enterprise",
        "codespaces", "security", "advisories", "apps", "collections", "events", "readme", "trends",
        "dashboard", "search", "issues", "pulls", "discussions", "organizations",
        "account", "site", "contact", "repositories", "stars", "watching", "new"
    )

    private fun enc(seg: String): String = Api.enc(seg)

    fun resolve(raw: String?): DeepLinkOutcome {
        if (raw.isNullOrBlank()) return DeepLinkOutcome.Unsupported(null)
        val uri = runCatching { java.net.URI(raw.trim()) }.getOrNull()
            ?: return DeepLinkOutcome.Unsupported(null)
        val host = uri.host?.lowercase() ?: return DeepLinkOutcome.Unsupported(null)
        if (host !in githubHosts) return DeepLinkOutcome.Unsupported(null)

        var path = uri.path.trim('/')
        if (path.endsWith(".git")) path = path.removeSuffix(".git")
        val segs = path.split('/').filter { it.isNotBlank() }

        // 附件 / 源码包直链：直接入下载队列
        if (isDirectDownload(host, path, segs)) return resolveDownload(raw, segs)

        // Gist 当前版本没有独立详情页
        if (host == "gist.github.com") return DeepLinkOutcome.Unsupported("gist")

        if (segs.isEmpty()) return DeepLinkOutcome.Unsupported(null)
        // /users/<login>、/orgs/<login> 是个人/组织主页，映射到站内用户页；
        // 再往下的 /users/<login>/packages/xxx、/orgs/<org>/people 之类是站点功能页，只能网页打开。
        if (segs.size >= 2 && segs[0].lowercase() in setOf("users", "orgs")) {
            return if (segs.size == 2) DeepLinkOutcome.Route("user/${enc(segs[1])}")
            else DeepLinkOutcome.Unsupported(null)
        }
        // 站点级路径不能按“用户名/仓库”处理：/settings/profile、/settings/tokens、
        // /marketplace/xxx、/sponsors/xxx、/topics/xxx、/apps/xxx 这些第二段都不是仓库名，
        // 以前只判单段，导致 /settings/profile 被当成仓库去查，最终报“仓库不存在或已删除”。
        if (segs[0].lowercase() in SITE_ROOTS) return DeepLinkOutcome.Unsupported(null)
        if (segs.size == 1) return DeepLinkOutcome.Route("user/${enc(segs[0])}")

        val owner = enc(segs[0])
        val repo = enc(segs[1])
        val full = "$owner/$repo"
        if (segs.size == 2) return DeepLinkOutcome.Route("repo/$owner/$repo")

        val kind = segs[2]
        fun repoRoute(tab: Int? = null) =
            DeepLinkOutcome.Route("repo/$owner/$repo", tab?.let { full to it })

        return when (kind) {
            "issues" -> {
                if (segs.size >= 4) DeepLinkOutcome.Route("issue/$owner/$repo/${segs[3]}")
                else repoRoute(TAB_ISSUES)
            }
            "pull", "pulls" -> {
                if (kind == "pull" && segs.size >= 4) DeepLinkOutcome.Route("pr/$owner/$repo/${segs[3]}")
                else repoRoute(TAB_PULLS)
            }
            "commit", "commits" -> {
                if (segs.size >= 4) DeepLinkOutcome.Route("commit/$owner/$repo/${segs[3]}")
                else repoRoute(TAB_COMMITS)
            }
            "actions", "workflows", "runs" -> {
                // 站点链接是 /actions/runs/<id>，REST 风格是 /runs/<id>；两种都直接进这次运行详情。
                val runSeg = when {
                    kind != "actions" && segs.size >= 4 -> segs[3]
                    kind == "actions" && segs.size >= 5 && segs[3] == "runs" -> segs[4]
                    else -> null
                }
                val runId = runSeg?.toLongOrNull()
                if (runId != null && runId > 0L) DeepLinkOutcome.Route("run/$owner/$repo/$runId")
                else repoRoute(TAB_WORKFLOWS)
            }
            "discussions" -> {
                if (segs.size >= 4) DeepLinkOutcome.Route("discussion/$owner/$repo/${segs[3]}")
                else repoRoute(TAB_DISCUSSIONS)
            }
            "releases" -> when {
                segs.size >= 5 && segs[3] == "tag" ->
                    DeepLinkOutcome.Route("releaseTag/$owner/$repo/${enc(segs[4])}")
                segs.size >= 4 && segs[3] == "download" -> resolveDownload(raw, segs)
                segs.size >= 4 -> {
                    val id = segs[3].toLongOrNull() ?: 0L
                    if (id > 0) DeepLinkOutcome.Route("release/$owner/$repo/$id")
                    else repoRoute(TAB_RELEASES)
                }
                else -> repoRoute(TAB_RELEASES)
            }
            "tree", "blob" -> {
                if (segs.size >= 4) {
                    val branch = enc(segs[3])
                    val rawPath = segs.drop(4).joinToString("/")
                    // 路径段里出现完整外链（://）说明这是站点链接被误当成仓库文件，
                    // 不进文件预览，交给内置 WebView / 浏览器打开，避免打开 404 错误页。
                    if (rawPath.contains("://")) return DeepLinkOutcome.Unsupported(null)
                    val filePath = enc(rawPath)
                    DeepLinkOutcome.Route("file?owner=$owner&repo=$repo&branch=$branch&path=$filePath")
                } else repoRoute(TAB_CODE)
            }
            "archive" -> resolveDownload(raw, segs)
            // 站点级页面（settings/login/marketplace/sponsors 等）或无法识别的路径，
            // 不在 App 内强转仓库路由；交给内置 WebView / 外部浏览器直接打开，避免开错页面。
            else -> DeepLinkOutcome.Unsupported(null)
        }
    }

    private fun isDirectDownload(host: String, path: String, segs: List<String>): Boolean {
        if (host == "objects.githubusercontent.com") return true
        if (host == "codeload.github.com") return true
        if (path.contains("/releases/download/")) return true
        // 源码包路径固定为 owner/repo/archive/...；blob 分支里的目录名 archive/ 不能误判为直链。
        if (segs.getOrNull(2) == "archive") return true
        return false
    }

    private fun resolveDownload(raw: String, segs: List<String>): DeepLinkOutcome.Download {
        // 链接里带未编码的裸 % 时，URLDecoder 会抛 IllegalArgumentException，必须兜住。
        fun dec(x: String) = runCatching { java.net.URLDecoder.decode(x, "UTF-8") }.getOrDefault(x)
        val last = segs.lastOrNull()?.let { Api.enc(dec(it)) } ?: "download.bin"
        val host = runCatching { java.net.URI(raw).host.lowercase() }.getOrNull() ?: ""
        // 源码包（codeload 的 owner/repo/zip|tar.gz/refs/heads/x，或站点上的 /archive/…）
        // 末段只是分支名（main/master），直接拿来当文件名会让不同仓库的源码包都叫 main，
        // 下载队列里互相顶掉；这里还原成 GitHub 自己的 owner-repo-ref.zip 形式。
        val archiveIdx = segs.indexOf("archive")
        val codeloadIdx = if (host == "codeload.github.com") segs.indexOfFirst { it == "zip" || it == "tar.gz" || it == "legacy.zip" || it == "legacy.tar.gz" } else -1
        val fmtIdx = if (codeloadIdx >= 2) codeloadIdx else if (archiveIdx in 1..2) archiveIdx else -1
        val name = if (fmtIdx >= 0 && segs.size > fmtIdx + 1) {
            val fmt = segs[fmtIdx]
            var ref = dec(segs.drop(fmtIdx + 1).joinToString("/"))
            ref = ref.removeSuffix(".zip").removeSuffix(".tar.gz").removePrefix("refs/heads/").removePrefix("refs/tags/")
            val suffix = if (fmt.contains("tar.gz")) ".tar.gz" else ".zip"
            val repoName = segs.getOrNull(1) ?: "repo"
            val ownerName = segs[0]
            "$ownerName-$repoName-" + (ref.ifBlank { "archive" }).replace("/", "-") + suffix
        } else last.ifBlank { "download.bin" }
        return DeepLinkOutcome.Download(raw, name)
    }
}
