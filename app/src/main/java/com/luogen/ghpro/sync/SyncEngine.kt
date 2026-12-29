package com.luogen.ghpro.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.ApiException
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.GhEvent
import com.luogen.ghpro.data.LocalNotice
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.Run
import com.luogen.ghpro.ui.Res
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object SyncEngine {

    private val lock = Mutex()
    private val notifLock = Mutex()

    data class Change(val title: String, val body: String, val kind: String, val route: String? = null,
                      val actorLogin: String? = null, val actorAvatarUrl: String? = null,
                      val ownerAvatarUrl: String? = null)

    private fun repoRoute(full: String): String = "repo/${full.trim('/')}"

    /** 仓库被删/转私：优先按 HTTP 状态码判定；message 仅作非 ApiException 的兜底。 */
    private fun isNotFound(e: Throwable): Boolean {
        (e as? ApiException)?.let { return it.code == 404 }
        return e.message?.contains("404") == true || e.message?.contains("Not Found", true) == true
    }

    private suspend fun commitRoute(full: String, branch: String?): String {
        val parts = full.split("/")
        if (parts.size != 2) return repoRoute(full)
        val sha = runCatching { Api.commits(parts[0], parts[1], branch, 1).items.firstOrNull()?.sha }.getOrNull()
        return if (!sha.isNullOrBlank()) "commit/$full/$sha" else repoRoute(full)
    }

    private fun notificationRoute(n: com.luogen.ghpro.data.Notification): String? {
        val full = n.repository?.full_name ?: return null
        val url = n.subject?.url ?: return repoRoute(full)
        Regex("/repos/([^/]+)/([^/]+)/(issues|pulls|discussions)/(\\d+)").find(url)?.let { m ->
            val (o, r, kind, num) = m.destructured
            val routeKind = when (kind) { "issues" -> "issue"; "pulls" -> "pr"; else -> "discussion" }
            return "$routeKind/$o/$r/$num"
        }
        Regex("/repos/([^/]+)/([^/]+)/releases/(\\d+)").find(url)?.let { m ->
            val (o, r, id) = m.destructured
            return "release/$o/$r/$id"
        }
        Regex("/repos/([^/]+)/([^/]+)/commits/([0-9a-fA-F]+)").find(url)?.let { m ->
            val (o, r, sha) = m.destructured
            return "commit/$o/$r/$sha"
        }
        Regex("/repos/([^/]+)/([^/]+)/actions/runs/(\\d+)").find(url)?.let { m ->
            val (o, r, id) = m.destructured
            return "run/$o/$r/$id"
        }
        return repoRoute(full)
    }

    private fun snapRoot(): JsonObject {
        val s = Cfg.snapshots
        return try {
            if (s.isBlank()) JsonObject() else JsonParser.parseString(s).asJsonObject
        } catch (e: Exception) { JsonObject() }
    }

    private fun save(root: JsonObject) {
        Cfg.snapshots = root.toString()
    }

    /**
     * 一次真实同步：先做通知，再按需做仓库/工作流全量扫描。
     * 通知和全量扫描使用两把独立的锁，全量扫描再慢也不会堵住 2 秒一次的通知巡检。
     */
    suspend fun syncOnce(ctx: Context, notify: Boolean = true, full: Boolean = true): List<Change> {
        val notifChanges = notifLock.withLock { syncNotificationsLocked(ctx, notify) }
        if (!full) return notifChanges
        val fullChanges = lock.withLock { syncFullLocked(ctx, notify) }
        return notifChanges + fullChanges
    }

    /** 只拉通知，给 WatchService 的 2 秒巡检用；不会被全量扫描锁住。 */
    suspend fun syncNotifications(ctx: Context, notify: Boolean = true): List<Change> =
        notifLock.withLock { syncNotificationsLocked(ctx, notify) }

    /** 全量扫描 Star / 仓库 / 工作流 / 发行版；和通知巡检并行，互不阻塞。 */
    suspend fun syncFull(ctx: Context, notify: Boolean = true): List<Change> =
        lock.withLock { syncFullLocked(ctx, notify) }

    private suspend fun syncNotificationsLocked(ctx: Context, notify: Boolean = true): List<Change> {
        val token = Cfg.token ?: return emptyList()
        Api.token = token
        val changes = ArrayList<Change>()
        val apiReleaseRoutes = HashSet<String>()

        // 1. 通知：通知和订阅仓库并行拉；通知本身不能排在第二个请求后面。
        try {
            val (list, serverWatchNames) = coroutineScope {
                val watchNames = async {
                    runCatching { Api.watchedRepos(1).items.map { it.full_name } }.getOrNull()
                }
                val notifications = Api.notifications(all = false)
                notifications to watchNames.await()
            }
            val seen = Cfg.lastSeenNotificationIds
            val firstRun = seen.isEmpty()
            val fresh = list.filter { n ->
                if (n.id in seen) return@filter false
                val repo = n.repository?.full_name ?: ""
                if (repo.isNotBlank() && Cfg.isRepoMuted(repo)) return@filter false
                // GitHub 会把“在某条议题/PR/发行版下参与过”标成 subscribed；用户没订阅仓库时，
                // 这些通知不再冒充“你关注的仓库”。自己的仓库仍然保留。
                if (n.reason == "subscribed" && serverWatchNames != null && repo.isNotBlank() &&
                    repo !in serverWatchNames && repo.substringBefore('/') != Cfg.login) return@filter false
                true
            }
            val newSeen = (seen + list.map { it.id }).toList().takeLast(300).toSet()
            if (newSeen != seen) Cfg.lastSeenNotificationIds = newSeen
            if (notify && fresh.isNotEmpty() && !firstRun) {
                fresh.take(5).forEach { n ->
                    val repo = n.repository?.full_name ?: ""
                    val subjectType = n.subject?.type ?: ""
                    val prNum = Regex("/pulls/(\\d+)").find(n.subject?.url ?: "")?.groupValues?.getOrNull(1)?.toIntOrNull()
                    var prMerged = false
                    var prState = ""
                    if (subjectType == "PullRequest" && (n.reason == "state_change" || n.reason == "merge") && prNum != null && repo.isNotBlank()) {
                        val parts = repo.split("/")
                        if (parts.size == 2) {
                            runCatching { Api.pull(parts[0], parts[1], prNum) }.getOrNull()?.let {
                                prMerged = it.merged || !it.merged_at.isNullOrBlank()
                                prState = it.state ?: ""
                            }
                        }
                    }
                    val title = when {
                        n.reason == "review_requested" && subjectType == "PullRequest" -> Res.t(R.string.csv_8e5cd51c77)
                        subjectType == "PullRequest" && prMerged -> Res.t(R.string.csv_0e45282cc3)
                        subjectType == "PullRequest" && n.reason == "state_change" && prState == "closed" -> Res.t(R.string.csv_bfb67046d4)
                        subjectType == "PullRequest" && n.reason == "state_change" -> Res.t(R.string.csv_dd5b672beb)
                        subjectType == "PullRequest" && n.reason == "subscribed" -> Res.t(R.string.csv_7ff9866cd3)
                        subjectType == "Issue" -> Res.t(R.string.csv_c994eb26ee)
                        subjectType == "Discussion" -> Res.t(R.string.csv_8b183b7a68)
                        subjectType == "Release" -> Res.t(R.string.csv_f142dbd801)
                        subjectType == "WorkflowRun" -> Res.t(R.string.csv_6d2142ebff)
                        subjectType == "RepositoryVulnerabilityAlert" -> Res.t(R.string.csv_84777ebf8b)
                        else -> Res.t(R.string.csv_2dfa2a6481)
                    }
                    val body = "${n.subject?.title ?: ""}\n$repo  ·  ${com.luogen.ghpro.ui.reasonCn(n.reason)}"
                    val route = notificationRoute(n)
                    // 发行版统一走下面的专用通知循环：既显示版本号/附件，也避免和“已读旧通知”互相覆盖。
                    if (subjectType != "Release") {
                        Notifier.generic(ctx, title, body, route,
                            avatarUrl = n.repository?.owner?.avatar_url)
                    }
                    changes.add(Change(title, body, when {
                        subjectType == "PullRequest" && prMerged -> "pull_merge"
                        subjectType == "PullRequest" -> "pull_state"
                        else -> "notification"
                    }, route, ownerAvatarUrl = n.repository?.owner?.avatar_url))
                }
            }
            // 独立补发发行版通知：即使这条 GitHub 通知之前已经被旧版本标记为已读，
            // 只要本机还没发过对应发行版通知，也补一次；已发过的路由持久化，后续不会重复。
            if (notify && !firstRun) {
                list.filter { it.subject?.type == "Release" }
                    .filter { recentIso(it.updated_at, 24 * 60 * 60_000L) }
                    .forEach { n ->
                        val repo = n.repository?.full_name ?: return@forEach
                        val route = notificationRoute(n) ?: return@forEach
                        if (route in apiReleaseRoutes || route in Cfg.releaseNotifiedRoutes) return@forEach
                        val parts = repo.split("/")
                        val relId = Regex("/releases/(\\d+)").find(n.subject?.url ?: "")
                            ?.groupValues?.getOrNull(1)?.toLongOrNull()
                        val rel = if (parts.size == 2 && relId != null) {
                            runCatching { Api.release(parts[0], parts[1], relId) }.getOrNull()
                        } else null
                        if (rel != null) {
                            Notifier.release(ctx, repo, rel.tag_name, rel.name, rel.assets ?: emptyList(), route,
                                avatarUrl = n.repository?.owner?.avatar_url)
                            apiReleaseRoutes.add(route)
                            Cfg.markReleaseNotified(route)
                        }
                    }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { }

        return changes
    }

    private suspend fun syncFullLocked(ctx: Context, notify: Boolean = true): List<Change> {
        val token = Cfg.token ?: return emptyList()
        Api.token = token
        val changes = ArrayList<Change>()
        val apiReleaseRoutes = HashSet<String>()
        val root = snapRoot()
        val repoSnap = root.getAsJsonObject("repos") ?: JsonObject().also { root.add("repos", it) }
        val runSnap = root.getAsJsonObject("runs") ?: JsonObject().also { root.add("runs", it) }
        val repoChecked = root.getAsJsonObject("repoChecked") ?: JsonObject().also { root.add("repoChecked", it) }
        val runChecked = root.getAsJsonObject("runChecked") ?: JsonObject().also { root.add("runChecked", it) }
        val eventSnap = root.getAsJsonObject("events") ?: JsonObject().also { root.add("events", it) }
        val myReposNow = HashSet<String>()
        // 服务端真实订阅仓库；全量扫描独立请求，不依赖通知流程。
        val serverWatchNames = runCatching { Api.watchedRepos(1).items.map { it.full_name } }.getOrNull()

        // 1.5 已 Star 的仓库被作者删除 / 转私有 / 改名：真实复查，发现就通知，不是靠列表消失猜
        try {
            val starredNow = ArrayList<String>()
            var sp = 1
            while (sp <= 3) {
                val pg = runCatching { Api.starred(sp) }.getOrNull() ?: break
                starredNow.addAll(pg.items.map { it.full_name })
                if (!pg.hasNext) break
                sp++
            }
            val starredSet = starredNow.toSet()
            val old = Cfg.starredSnapshot
            if (old.isNotEmpty()) {
                (old - starredSet).filter { !Cfg.isRepoMuted(it) }.take(3).forEach { gone ->
                    val parts = gone.split("/")
                    if (parts.size == 2) {
                        val still = runCatching { Api.repo(parts[0], parts[1]) }
                        val e = still.exceptionOrNull()
                        if (still.isSuccess) {
                            val fresh = still.getOrNull()
                            if (fresh?.full_name != null && fresh.full_name != gone) {
                            val body = Res.t(R.string.repo_rename_body, gone, fresh.full_name)
                                if (notify) Notifier.generic(ctx, Res.t(R.string.csv_a56799449f), body, repoRoute(fresh?.full_name ?: gone),
                                    avatarUrl = fresh?.owner?.avatar_url)
                                changes.add(Change(Res.t(R.string.csv_a56799449f), body, "repo_rename", repoRoute(fresh?.full_name ?: gone),
                                    ownerAvatarUrl = fresh?.owner?.avatar_url))
                            }
                        } else if (e != null && isNotFound(e)) {
                            val body = Res.t(R.string.repo_gone_body, gone)
                            if (notify && !Cfg.isRepoMuted(gone)) Notifier.generic(ctx, Res.t(R.string.csv_8e2c95a28e), body)
                            if (!Cfg.isRepoMuted(gone)) changes.add(Change(Res.t(R.string.csv_8e2c95a28e), body, "repo_gone"))
                        }
                    }
                }
            }
            Cfg.starredSnapshot = starredSet
            Cfg.replaceStarred(starredSet)
        } catch (e: Exception) { }

        // 2. 我的仓库 Star / 更新时间变化
        try {
            val repos = ArrayList<Repo>()
            var mp = 1
            while (mp <= 3) {
                val pg = Api.myRepos(mp, 100)
                repos.addAll(pg.items)
                if (!pg.hasNext) break
                mp++
            }
            repos.forEach { r ->
                val key = r.full_name
                myReposNow.add(key)
                val old = repoSnap.getAsJsonObject(key)
                if (old != null) {
                    val oldStars = old.get("stars")?.asInt ?: 0
                    if (r.stargazers_count > oldStars) {
                        val body = Res.t(R.string.star_body, r.full_name, r.stargazers_count)
                        if (!Cfg.isRepoMuted(r.full_name)) {
                            if (notify) Notifier.generic(ctx, Res.t(R.string.star_title_count, r.stargazers_count - oldStars), body, repoRoute(r.full_name),
                                avatarUrl = r.owner?.avatar_url)
                            changes.add(Change(Res.t(R.string.csv_c8807ac295), body, "star", repoRoute(r.full_name),
                                ownerAvatarUrl = r.owner?.avatar_url))
                        }
                    }
                    val oldPushed = old.get("pushed")?.asString
                    if (oldPushed != null && r.pushed_at != null && oldPushed != r.pushed_at) {
                        val body = Res.t(R.string.push_body, r.full_name, r.default_branch ?: "main")
                        val route = commitRoute(r.full_name, r.default_branch)
                        if (!Cfg.isRepoMuted(r.full_name)) {
                            if (notify) Notifier.generic(ctx, Res.t(R.string.csv_e3cfcb6519), body, route,
                                avatarUrl = r.owner?.avatar_url)
                            changes.add(Change(Res.t(R.string.csv_e3cfcb6519), body, "push", route,
                                ownerAvatarUrl = r.owner?.avatar_url))
                        }
                    }
                }
                val o = JsonObject().apply {
                    addProperty("stars", r.stargazers_count)
                    addProperty("pushed", r.pushed_at ?: "")
                    addProperty("updated", r.updated_at ?: "")
                }
                repoSnap.add(key, o)
            }
        } catch (e: Exception) { }

        // 3. 工作流：关注/Star 的仓库 + 自己参与（含别人仓库）的最近仓库
        fun handleRun(full: String, run: Run) {
            val key = run.id.toString()
            val old = runSnap.getAsJsonObject(key)
            val oldStatus = old?.get("status")?.asString
            val oldConclusion = old?.get("conclusion")?.asString?.takeIf { it != "null" }
            val finished = run.conclusion != null && run.status == "completed"
            val justFinished = oldStatus != null && oldConclusion.isNullOrBlank() && finished
            // 第一次同步/新仓库：只提醒最近完成的，避免把历史工作流全部弹一遍。
            val firstSeenFinished = old == null && finished && recentIso(run.created_at, 30 * 60_000L)
            if (justFinished || firstSeenFinished) {
                val ok = run.conclusion == "success"
                val conclusionLabel = conclusionRes(run.conclusion)
                val title = if (ok) Res.t(R.string.run_success_title, full) else Res.t(R.string.run_failure_title, conclusionLabel, full)
                val body = Res.t(R.string.run_body, run.display_title ?: run.name ?: "", run.head_branch ?: "-", com.luogen.ghpro.ui.durationText(run.run_started_at, run.updated_at))
                val route = "run/$full/${run.id}"
                val muted = Cfg.isRepoMuted(full)
                // 大图标优先显示仓库（组织）头像；缓存里没有仓库时回退触发工作流的操作者头像。
                val runAvatar = com.luogen.ghpro.ui.UiCache.repoData[full]?.owner?.avatar_url ?: run.actor?.avatar_url
                if (notify && !muted) Notifier.actionDone(ctx, title, body, full, run.html_url, route, avatarUrl = runAvatar)
                if (!muted) changes.add(Change(title, body, "run", route, ownerAvatarUrl = runAvatar))
            } else if (old == null && (run.status == "in_progress" || run.status == "queued") && recentIso(run.created_at, 2 * 60 * 60_000L)) {
                val title = Res.t(R.string.run_start_title, full)
                val body = Res.t(R.string.run_start_body, run.display_title ?: run.name ?: "")
                val route = "run/$full/${run.id}"
                val runAvatar = com.luogen.ghpro.ui.UiCache.repoData[full]?.owner?.avatar_url ?: run.actor?.avatar_url
                if (!Cfg.isRepoMuted(full)) {
                    changes.add(Change(title, body, "run_start", route, ownerAvatarUrl = runAvatar))
                    if (notify) Notifier.generic(ctx, title, body, route, avatarUrl = runAvatar)
                }
            }
            val o2 = JsonObject().apply {
                addProperty("status", run.status)
                addProperty("conclusion", run.conclusion ?: "")
                addProperty("repo", full)
                addProperty("name", run.display_title ?: run.name ?: "")
            }
            runSnap.add(key, o2)
        }

        try {
            // 服务端真实订阅的仓库 + 自己的仓库 + 本机关注的仓库都要看发行版；
            // 自己的仓库即使没手动 Watch，也能收到新发行版，不会出现“仓库里有发行版但 App 不提醒”。
            val ownRepos = runCatching { Api.myRepos(1, 30).items.map { it.full_name } }.getOrDefault(emptyList())
            val watch = (ownRepos + Cfg.watchRepos + serverWatchNames.orEmpty())
                .distinct().take(60)
            watch.forEach { full ->
                val parts = full.split("/")
                if (parts.size != 2) return@forEach
                val (o, r) = parts
                val muted = Cfg.isRepoMuted(full)
                val now = System.currentTimeMillis()
                val repoDue = now - (repoChecked.get(full)?.asLong ?: 0L) >= 30_000L
                if (!muted && repoDue) {
                    repoChecked.addProperty(full, now)
                    val repo = runCatching { Api.repo(o, r) }.getOrNull()
                    val rel = Api.latestRelease(o, r)?.takeIf { !it.draft }
                    // 发行版/推送通知大图标：仓库（组织）头像优先；仓库拉取失败时回退发行版作者头像。
                    val repoAvatar = repo?.owner?.avatar_url ?: rel?.author?.avatar_url
                    val oldRepo = repoSnap.getAsJsonObject(full)
                    // 升级到带发行版通知的版本后，即使快照里已经记了同一个版本（例如手动同步时静默更新了快照），
                    // 只要 24 小时内发布过且本机没真正发过通知，就补一次，解决“仓库里有新发行版但没收到通知”。
                    if (notify && rel != null) {
                        val latestRoute = rel.id.takeIf { it > 0 }?.let { "release/$full/$it" }
                        val published = rel.published_at ?: rel.created_at
                        if (latestRoute != null && recentIso(published, 24 * 60 * 60_000L) &&
                            latestRoute !in apiReleaseRoutes && latestRoute !in Cfg.releaseNotifiedRoutes) {
                            Notifier.release(ctx, full, rel.tag_name, rel.name, rel.assets ?: emptyList(), latestRoute,
                                avatarUrl = repoAvatar)
                            apiReleaseRoutes.add(latestRoute)
                            Cfg.markReleaseNotified(latestRoute)
                            val fileNames = rel.assets?.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } } ?: emptyList()
                            val fileLine = if (fileNames.isEmpty()) "" else "\n${Res.t(R.string.release_files_line, fileNames.take(5).joinToString("、"))}"
                            val body = Res.t(R.string.release_backfill_body, full, rel.tag_name) + fileLine
                            Cfg.addLocalNotice(LocalNotice(
                                id = "local:release-backfill:${rel.id}",
                                title = Res.t(R.string.release_new_title, rel.tag_name, full),
                                body = body,
                                route = latestRoute,
                                kind = "release",
                                time = System.currentTimeMillis(),
                                ownerAvatarUrl = repoAvatar
                            ))
                            Bus.poke()
                        }
                    }
                    if (repo != null && oldRepo != null) {
                        val oldPushed = oldRepo.get("pushed")?.asString
                        if (oldPushed != null && repo.pushed_at != null && oldPushed != repo.pushed_at) {
                            val body = Res.t(R.string.push_body, full, repo.default_branch ?: "main")
                            val route = commitRoute(full, repo.default_branch)
                            Notifier.generic(ctx, Res.t(R.string.csv_fd52cfff1a), body, route, avatarUrl = repoAvatar)
                            changes.add(Change(Res.t(R.string.csv_fd52cfff1a), body, "push", route, ownerAvatarUrl = repoAvatar))
                        }
                        val oldTag = oldRepo.get("release")?.asString
                        val newTag = rel?.tag_name ?: ""
                        val assets = rel?.assets?.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } } ?: emptyList()
                        if (oldTag != null && oldTag != newTag && newTag.isNotBlank()) {
                            val apk = assets.firstOrNull { it.endsWith(".apk", true) }
                            val fileLine = when {
                                apk != null -> "\n${Res.t(R.string.release_files_line, apk)}"
                                assets.isNotEmpty() -> "\n${Res.t(R.string.release_files_line, assets.take(4).joinToString("、"))}"
                                else -> ""
                            }
                            val body = Res.t(R.string.release_body, full, newTag, fileLine)
                            val route = rel?.id?.takeIf { it > 0 }?.let { "release/$full/$it" } ?: repoRoute(full)
                            if (notify && route !in apiReleaseRoutes && route !in Cfg.releaseNotifiedRoutes) {
                                Notifier.release(ctx, full, newTag, rel?.name, rel?.assets ?: emptyList(), route,
                                    avatarUrl = repoAvatar)
                                apiReleaseRoutes.add(route)
                                Cfg.markReleaseNotified(route)
                            }
                            changes.add(Change(Res.t(R.string.release_new_title, newTag, full), body, "release", route, ownerAvatarUrl = repoAvatar))
                        } else {
                            // 同一个发行版后来又传附件：也要提醒，并点名新增文件
                            val hadAssets = oldRepo.has("assets")
                            val oldAssets = oldRepo.get("assets")?.asString ?: ""
                            val newAssets = assets.joinToString("|")
                            if (oldTag != null && hadAssets && newTag.isNotBlank() && oldAssets != newAssets) {
                                val oldList = oldAssets.split("|").filter { it.isNotBlank() }
                                val added = assets.filter { it !in oldList }
                                val body = if (added.isEmpty()) {
                                    Res.t(R.string.release_asset_body_changed, full, newTag)
                                } else {
                                    Res.t(R.string.release_asset_body_added, full, newTag, added.take(5).joinToString("、"))
                                }
                                val route = rel?.id?.takeIf { it > 0 }?.let { "release/$full/$it" } ?: repoRoute(full)
                                if (notify && route !in apiReleaseRoutes && route !in Cfg.releaseNotifiedRoutes) {
                                    val addedAssets = rel?.assets?.filter { it.name in added } ?: emptyList()
                                    Notifier.release(ctx, full, newTag, rel?.name, rel?.assets ?: emptyList(), route,
                                        isAssetUpdate = true, addedAssets = addedAssets, avatarUrl = repoAvatar)
                                    apiReleaseRoutes.add(route)
                                    Cfg.markReleaseNotified(route)
                                }
                                val title = if (added.isEmpty()) Res.t(R.string.release_asset_title_changed, newTag, full)
                                else Res.t(R.string.release_asset_title_added, newTag, full)
                                changes.add(Change(title, body, "release_asset", route, ownerAvatarUrl = repoAvatar))
                            }
                        }
                    }
                    if (repo != null) {
                        val o3 = JsonObject().apply {
                            addProperty("stars", repo.stargazers_count)
                            addProperty("pushed", repo.pushed_at ?: "")
                            addProperty("updated", repo.updated_at ?: "")
                            addProperty("release", rel?.tag_name ?: "")
                            addProperty("assets", rel?.assets?.mapNotNull { it.name }?.joinToString("|") ?: "")
                        }
                        repoSnap.add(full, o3)
                    }
                }
            }

            // 工作流只为服务端真实订阅的仓库轮询；自己的仓库也不再自动算关注。
            // 每轮最多查 10 个到期仓库，每个仓库 60 秒最多查一次，避免一次打几十个请求把加载拖慢。
            val nowRuns = System.currentTimeMillis()
            val dueRuns = watch.distinct()
                .filter { nowRuns - (runChecked.get(it)?.asLong ?: 0L) >= 30_000L }
                .take(10)
            dueRuns.forEach { full ->
                runChecked.addProperty(full, nowRuns)
                val p = full.split("/")
                if (p.size == 2) {
                    val runs = runCatching { Api.runs(p[0], p[1], 1).first }.getOrDefault(emptyList())
                    runs.take(3).forEach { run -> handleRun(full, run) }
                }
            }

            // 4. Fork / Watch / Follow 事件：GitHub 通知接口不一定覆盖复刻、订阅仓库和被关注。
            try {
                val firstEventRun = eventSnap.size() == 0
                val seenEventIds = HashSet<String>()
                fun handleEvent(e: GhEvent) {
                    if (e.id.isBlank()) return
                    seenEventIds.add(e.id)
                    if (eventSnap.has(e.id)) return
                    val actor = e.actor?.login?.takeIf { it.isNotBlank() } ?: return
                    // 事件流里仓库对象精简：full_name 常缺失，owner/repo 写在 name 字段（owner/repo）。
                    val repo = e.repo?.full_name?.takeIf { it.contains('/') }
                        ?: e.repo?.name?.takeIf { it.contains('/') } ?: ""
                    val actorAvatar = e.actor?.avatar_url
                    var title: String
                    var body: String
                    var route: String?
                    var kind: String
                    // 仓库（组织）头像优先取仓库缓存；事件流不带 owner 时回退操作者头像，绝不退化成空。
                    var repoAvatar: String? = com.luogen.ghpro.ui.UiCache.repoData[repo]?.owner?.avatar_url ?: e.repo?.owner?.avatar_url ?: actorAvatar
                    when (e.type) {
                        "ForkEvent" -> {
                            if (repo.isBlank() || actor.equals(Cfg.login, true)) return
                            title = Res.t(R.string.fork_notify_title)
                            body = Res.t(R.string.fork_notify_body, actor, repo)
                            route = repoRoute(repo)
                            kind = "fork"
                        }
                        "WatchEvent" -> {
                            if (repo.isBlank() || actor.equals(Cfg.login, true)) return
                            title = Res.t(R.string.watch_notify_title)
                            body = Res.t(R.string.watch_notify_body, actor, repo)
                            route = repoRoute(repo)
                            kind = "watch"
                        }
                        "StarEvent" -> {
                            if (repo.isBlank() || actor.equals(Cfg.login, true)) return
                            title = Res.t(R.string.star_event_title)
                            body = Res.t(R.string.star_event_body, actor, repo)
                            route = repoRoute(repo)
                            kind = "star"
                        }
                        "FollowEvent" -> {
                            val target = eventTargetLogin(e) ?: return
                            if (!target.equals(Cfg.login, true)) return
                            title = Res.t(R.string.follow_notify_title)
                            body = Res.t(R.string.follow_notify_body, actor)
                            route = "user/$actor"
                            kind = "follow"
                            repoAvatar = actorAvatar
                        }
                        "IssuesEvent" -> {
                            if (repo.isBlank()) return
                            val issue = eventPayloadMap(e)?.get("issue") as? Map<*, *> ?: return
                            val num = issue["number"]?.toString()?.toIntOrNull() ?: return
                            val issueTitle = issue["title"]?.toString().orEmpty()
                            title = Res.t(R.string.issue_event_title)
                            body = Res.t(R.string.issue_event_body, actor, repo, issueTitle)
                            route = "issue/$repo/$num"
                            kind = "issue"
                        }
                        "PullRequestEvent" -> {
                            if (repo.isBlank()) return
                            val pr = eventPayloadMap(e)?.get("pull_request") as? Map<*, *> ?: return
                            val num = pr["number"]?.toString()?.toIntOrNull() ?: return
                            val prTitle = pr["title"]?.toString().orEmpty()
                            title = Res.t(R.string.pr_event_title)
                            body = Res.t(R.string.pr_event_body, actor, repo, prTitle)
                            route = "pr/$repo/$num"
                            kind = "pr"
                        }
                        "IssueCommentEvent" -> {
                            if (repo.isBlank()) return
                            val issue = eventPayloadMap(e)?.get("issue") as? Map<*, *> ?: return
                            val num = issue["number"]?.toString()?.toIntOrNull() ?: return
                            val issueTitle = issue["title"]?.toString().orEmpty()
                            val isPr = issue["pull_request"] != null
                            title = Res.t(R.string.issue_comment_title)
                            body = Res.t(R.string.issue_comment_body, actor, repo, issueTitle)
                            route = (if (isPr) "pr/" else "issue/") + "$repo/$num"
                            kind = "issue_comment"
                        }
                        else -> return
                    }
                    // Follow 没有仓库，大图标显示操作者头像；其余事件显示仓库（组织）头像。
                    val avatarUrl = if (kind == "follow") actorAvatar else repoAvatar
                    if (!firstEventRun && !Cfg.isRepoMuted(repo)) {
                        if (notify) Notifier.generic(ctx, title, body, route, avatarUrl = avatarUrl)
                        changes.add(Change(title, body, kind, route, actorLogin = actor, actorAvatarUrl = actorAvatar,
                            ownerAvatarUrl = repoAvatar))
                    }
                }
                watch.distinct().take(10).forEach { full ->
                    val parts = full.split("/")
                    if (parts.size == 2) {
                        runCatching { Api.repoEvents(parts[0], parts[1]) }
                            .getOrDefault(emptyList()).take(10).forEach(::handleEvent)
                    }
                }
                if (!Cfg.login.isNullOrBlank()) {
                    runCatching { Api.receivedEvents(Cfg.login!!) }
                        .getOrDefault(emptyList()).take(20).forEach(::handleEvent)
                }
                eventSnap.entrySet().filter { it.key !in seenEventIds }.forEach { eventSnap.remove(it.key) }
            } catch (e: Exception) { }
        } catch (e: Exception) { }

        if (notify && changes.isNotEmpty()) {
            val stamp = System.currentTimeMillis()
            changes.forEachIndexed { i, c ->
                // GitHub notifications 接口已经会展示的事件不再重复记一份，避免通知页出现两条。
                // 发行版例外：接口没有覆盖时，轮询到的真实发行版也要能在通知页看到；接口已覆盖才跳过。
                if (c.kind in setOf("notification", "repo_gone", "repo_rename", "pull_state", "pull_merge")) return@forEachIndexed
                if ((c.kind == "release" || c.kind == "release_asset") && c.route != null && c.route in Cfg.releaseNotifiedRoutes && c.route !in apiReleaseRoutes) return@forEachIndexed
                Cfg.addLocalNotice(LocalNotice(
                    id = "local:$stamp:$i:${c.kind}",
                    title = c.title,
                    body = c.body,
                    route = c.route,
                    kind = c.kind,
                    time = stamp,
                    actorLogin = c.actorLogin,
                    actorAvatarUrl = c.actorAvatarUrl,
                    ownerAvatarUrl = c.ownerAvatarUrl
                ))
            }
        }
        save(root)
        if (changes.isNotEmpty()) Bus.poke()
        return changes
    }

    private fun eventPayloadMap(e: GhEvent): Map<String, Any?>? =
        (e.payload as? Map<*, *>)?.entries?.associate { (k, v) -> (k?.toString() ?: "") to v }

    private fun eventTargetLogin(e: GhEvent): String? {
        val target = eventPayloadMap(e)?.get("target") as? Map<*, *>
        return target?.get("login")?.toString()?.takeIf { it.isNotBlank() }
    }

    private fun recentIso(iso: String?, windowMs: Long): Boolean {
        if (iso.isNullOrBlank()) return false
        return try {
            val sec = Duration.between(Instant.parse(iso), Instant.now()).seconds
            sec in 0..(windowMs / 1000L)
        } catch (e: Exception) { false }
    }

    private fun conclusionRes(c: String?): String = when (c) {
        "success" -> Res.t(R.string.success)
        "failure" -> Res.t(R.string.failure)
        "cancelled" -> Res.t(R.string.cancelled)
        "timed_out" -> Res.t(R.string.timed_out)
        "skipped" -> Res.t(R.string.skipped)
        "startup_failure" -> Res.t(R.string.startup_failure)
        else -> c ?: Res.t(R.string.completed)
    }

    suspend fun events(login: String): List<GhEvent> = try { Api.userEvents(login) } catch (e: Exception) { emptyList() }
}

object SyncScheduler {
    const val PERIODIC = "ghpro_periodic_sync"

    fun schedule(ctx: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        try {
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req
            )
        } catch (e: Exception) { }
    }
}

class SyncWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        val token = Cfg.token
        if (token.isNullOrBlank()) return Result.success()
        // 周期任务每 15 分钟被系统唤醒一次：顺便检查实时监听服务还在不在。
        // 这里被系统拒绝启动前台服务是常态（Android 12+ 后台限制），runCatching 兜住即可，
        // 至少保证这次同步照做，通知不会漏。
        if (Cfg.watchEnabled && !WatchService.running.value) {
            runCatching { WatchService.start(applicationContext) }
        }
        return try {
            kotlinx.coroutines.runBlocking { SyncEngine.syncOnce(applicationContext, true) }
            Result.success()
        } catch (e: Exception) {
            Result.retry()
        }
    }
}
