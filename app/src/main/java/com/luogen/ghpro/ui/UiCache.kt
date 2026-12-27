package com.luogen.ghpro.ui

import com.luogen.ghpro.data.CodeItem
import com.luogen.ghpro.data.GitCommit
import com.luogen.ghpro.data.Issue
import com.luogen.ghpro.data.PullRequest
import com.luogen.ghpro.data.Release
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.Run
import com.luogen.ghpro.data.Job
import com.luogen.ghpro.data.Artifact
import com.luogen.ghpro.data.User
import com.luogen.ghpro.data.Discussion
import com.luogen.ghpro.data.Notification

/**
 * 页面级内存缓存：从详情页返回、切到别的 App 再回来、横竖屏切换时，
 * 列表数据与滚动位置都还在，不会再重新请求、也不会跳回顶部。
 * 进程被系统回收时缓存自然失效，最多重新加载一次。
 */
data class HomeSnap(val repos: List<Repo>, val page: Int, val hasNext: Boolean)

data class NotifSnap(val list: List<Notification>, val index: Int, val offset: Int)
data class FeaturedSnap(val list: List<Repo>, val total: Long, val lastSync: Long, val index: Int, val offset: Int)

private fun <K, V> lruCache(max: Int) = object : LinkedHashMap<K, V>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, V>?): Boolean = size > max
}

object UiCache {

    // ---------------- 更多 / 更多 GitHub 能力 ----------------
    /** 卡片 key -> 是否展开；从内置 WebView 返回后仍保持展开，不用重新下拉。 */
    val moreOpen = HashMap<String, Boolean>()
    /** 卡片 key -> 已拉到的 JSON；返回后直接复用，不再重新请求也不闪空白。 */
    val moreText = HashMap<String, String>()

    // ---------------- 通知 ----------------
    var notifAll = false
    val notifSnaps = HashMap<Boolean, NotifSnap>()

    // ---------------- 精选仓库 ----------------
    var featuredSort = "stars"
    val featuredSnaps = HashMap<String, FeaturedSnap>()

    // ---------------- 正在删除 ----------------
    /** "owner/name|branch" -> 正在提交删除；自动刷新先让路，避免旧列表把文件“闪回来” */
    val deletingCode = HashSet<String>()

    // ---------------- 订阅管理 ----------------
    var subsTab = 0
    var subsSort = "time_desc"
    var subsScrollIndex = 0
    var subsScrollOffset = 0
    var subsRepos: List<Repo> = emptyList()
    var subsUsers: List<User> = emptyList()

    // ---------------- 首页 ----------------
    var homeLoaded = false
    var homeTab = 0
    var homeSort = "updated"
    var homeMe: User? = null
    var homeRepos: List<Repo> = emptyList()
    val homeSnaps = HashMap<String, HomeSnap>()   // "tab|sort" -> 上次列表，切 tab 秒显示
    var homePage = 1
    var homeHasNext = false
    var homeIndex = 0
    var homeOffset = 0

    fun invalidateHome() {
        homeLoaded = false
        homeRepos = emptyList()
        homeSnaps.clear()
        homePage = 1
        homeHasNext = false
        homeIndex = 0
        homeOffset = 0
    }

    // ---------------- 仓库详情 ----------------
    val repoData = lruCache<String, Repo>(40)
    val repoLangs = lruCache<String, Map<String, Long>>(40)
    val repoStarred = HashMap<String, Boolean>()
    val repoWatching = HashMap<String, Boolean>()
    /** 本地刚订阅/取消订阅的时间；GitHub 的 /user/subscriptions 有短暂延迟，不能立刻被旧结果覆盖。 */
    private val repoWatchAt = HashMap<String, Long>()
    val repoWatchSnap = HashMap<String, Repo>()
    val userFollowing = HashMap<String, Boolean>()
    private val userFollowAt = HashMap<String, Long>()
    val userFollowSnap = HashMap<String, User>()
    val repoTab = HashMap<String, Int>()

    private const val LOCAL_SUB_GRACE_MS = 90_000L

    fun setRepoWatch(key: String, on: Boolean, at: Long = System.currentTimeMillis()) {
        repoWatching[key] = on
        repoWatchAt[key] = at
        if (on) repoData[key]?.let { repoWatchSnap[key] = it }
    }

    fun repoWatchOverride(key: String): Boolean? {
        val at = repoWatchAt[key] ?: return null
        if (System.currentTimeMillis() - at > LOCAL_SUB_GRACE_MS) {
            repoWatchAt.remove(key); return null
        }
        return repoWatching[key]
    }

    fun setFollow(login: String, on: Boolean, at: Long = System.currentTimeMillis()) {
        userFollowing[login] = on
        userFollowAt[login] = at
        if (on) userData[login]?.let { userFollowSnap[login] = it }
    }

    fun followOverride(login: String): Boolean? {
        val at = userFollowAt[login] ?: return null
        if (System.currentTimeMillis() - at > LOCAL_SUB_GRACE_MS) {
            userFollowAt.remove(login); return null
        }
        return userFollowing[login]
    }

    fun invalidateRepo(full: String) {
        repoData.remove(full)
        repoLangs.remove(full)
        repoStarred.remove(full)
        repoWatching.remove(full)
    }

    // ---------------- 用户主页 ----------------
    val userData = lruCache<String, User>(30)
    val userRepos = lruCache<String, List<Repo>>(30)
    val userTab = HashMap<String, Int>()
    val userIndex = HashMap<String, Int>()

    // ---------------- 代码浏览 ----------------
    val codePath = HashMap<String, String>()          // owner/name|branch -> 当前目录
    val codeListing = lruCache<String, com.luogen.ghpro.data.DirListing>(24) // owner/name|branch|path
    val fileContent = lruCache<String, String>(16)       // owner/name|branch|path
    val codeScroll = HashMap<String, Int>()
    val codeScrollOffset = HashMap<String, Int>()

    // ---------------- 仓库各 Tab 列表 ----------------
    val repoRuns = lruCache<String, List<Run>>(24)
    val runData = lruCache<Long, Run>(80)
    val runJobs = lruCache<Long, List<Job>>(50)
    val runArtifacts = lruCache<Long, List<Artifact>>(50)
    val repoIssues = lruCache<String, List<Issue>>(24)
    /** owner/name -> 议题筛选；返回详情时不会又跳回“打开中”。 */
    val issueFilter = HashMap<String, String>()
    val issueIndex = HashMap<String, Int>()
    val issueOffset = HashMap<String, Int>()
    val issueSyncAt = HashMap<String, Long>()
    val issueOverrides = HashMap<String, Pair<Issue, Long>>()   // owner/name#number -> 本地乐观状态（10 秒内不被服务端旧数据覆盖）
    val repoPulls = lruCache<String, List<PullRequest>>(24)
    val pullFilter = HashMap<String, String>()
    val pullIndex = HashMap<String, Int>()
    val pullOffset = HashMap<String, Int>()
    val pullSyncAt = HashMap<String, Long>()
    val repoReleases = lruCache<String, List<Release>>(24)
    val repoContributors = lruCache<String, List<User>>(24)
    val repoDiscussions = lruCache<String, List<Discussion>>(24)
    /** owner/name -> 深链待定位的发行版 id / tag；按仓库隔离，避免跨仓库串号。 */
    val pendingRelease = HashMap<String, Long>()
    val pendingReleaseTag = HashMap<String, String>()
    val repoCommits = HashMap<String, List<GitCommit>>()
    /** owner/name -> 概览页滚动位置；切到代码/议题再切回来不会被强行拉回顶部。 */
    val repoOverviewScroll = HashMap<String, Int>()
    /** owner/name -> 已加载过的真实 README；切页签不重复请求，也避免内容先空后长导致位置错乱。LRU 限制常驻内存上限。 */
    val repoReadme = lruCache<String, String>(20)
    val repoReadmeLoaded = HashSet<String>()
    /** owner/name#number -> 讨论详情滚动位置；点评论头像看主页再返回，仍停在原处。 */
    val discussionScroll = HashMap<String, Int>()
    /** owner/name#number -> 议题详情滚动位置；点评论头像看主页再返回，仍停在原处。 */
    val issueScroll = HashMap<String, Int>()

    // ---------------- 下载管理 ----------------
    /** 下载列表滚动位置；点“定位仓库”再返回时保持用户刚才看到的那一条。 */
    var downloadsIndex = 0
    var downloadsOffset = 0

    // ---------------- 新建议题选仓库 ----------------
    var pickMine: List<Repo> = emptyList()
    var pickStarred: List<Repo> = emptyList()
    var pickIndex = 0
    var pickOffset = 0

    // ---------------- 搜索 ----------------
    var searchRan = false
    var searchKey = ""
    var searchQuery = ""
    var searchType = 0
    var searchLang: String? = null
    var searchSort: String? = null
    var searchRepos: List<Repo> = emptyList()
    var searchUsers: List<User> = emptyList()
    var searchCodes: List<CodeItem> = emptyList()
    var searchIssues: List<Issue> = emptyList()
    var searchTotal: Long = 0
    var searchPage = 1
    var searchHasNext = false
    var searchIndex = 0
    var searchOffset = 0

    /**
     * 切换 / 删除账号后清空账号相关的界面缓存，避免把上一个账号的 Star、订阅、首页仓库、
     * 用户主页等数据串到新账号。通知快照与下载历史不属于账号界面缓存，保留不动。
     */
    fun invalidateAccountScoped() {
        invalidateHome()

        featuredSnaps.clear()
        subsTab = 0; subsSort = "time_desc"; subsScrollIndex = 0; subsScrollOffset = 0
        subsRepos = emptyList(); subsUsers = emptyList()

        repoData.clear(); repoLangs.clear(); repoStarred.clear(); repoWatching.clear()
        repoWatchAt.clear(); repoWatchSnap.clear(); userFollowing.clear(); userFollowAt.clear()
        userFollowSnap.clear(); repoTab.clear()

        userData.clear(); userRepos.clear(); userTab.clear(); userIndex.clear()

        codePath.clear(); codeListing.clear(); fileContent.clear(); codeScroll.clear(); codeScrollOffset.clear()

        repoRuns.clear(); runData.clear(); runJobs.clear(); runArtifacts.clear()
        repoIssues.clear(); issueFilter.clear(); issueIndex.clear(); issueOffset.clear()
        issueSyncAt.clear(); issueOverrides.clear()
        repoPulls.clear(); pullFilter.clear(); pullIndex.clear(); pullOffset.clear(); pullSyncAt.clear()
        repoReleases.clear(); repoContributors.clear(); repoDiscussions.clear()
        pendingRelease.clear(); pendingReleaseTag.clear()
        repoCommits.clear(); repoOverviewScroll.clear()
        discussionScroll.clear(); issueScroll.clear()

        pickMine = emptyList(); pickStarred = emptyList(); pickIndex = 0; pickOffset = 0

        searchRan = false; searchKey = ""; searchQuery = ""; searchType = 0; searchLang = null; searchSort = null
        searchRepos = emptyList(); searchUsers = emptyList(); searchCodes = emptyList(); searchIssues = emptyList()
        searchTotal = 0; searchPage = 1; searchHasNext = false; searchIndex = 0; searchOffset = 0
    }
}
