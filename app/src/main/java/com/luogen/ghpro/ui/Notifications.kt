package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Notification
import com.luogen.ghpro.data.NotificationSubject
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.LocalNotice
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 把 App 自己记录的工作流/PR/发行版动态转换成通知列表项，旧的 GitHub 通知接口没有这些也要能看到。 */
private fun LocalNotice.asNotification(): Notification {
    val seg = (route ?: "").split("/")
    val full = if (seg.size >= 3) "${seg[1]}/${seg[2]}" else ""
    val type = when (kind) {
        "run", "run_start" -> "WorkflowRun"
        "pull", "pull_merge", "pull_state", "pr" -> "PullRequest"
        "issue", "issue_comment" -> "Issue"
        "release", "release_asset" -> "Release"
        "push" -> "Commit"
        else -> "Notification"
    }
    val reason = when (kind) {
        "run", "run_start" -> "ci_activity"
        "pull", "pr" -> "review_requested"
        "pull_merge", "pull_state" -> "state_change"
        "issue", "issue_comment" -> "comment"
        "release" -> "release"
        "release_asset" -> "release_asset"
        else -> kind
    }
    return Notification(
        id = id,
        unread = id !in Cfg.notifReadIds,
        reason = reason,
        updated_at = try { java.time.Instant.ofEpochMilli(time).toString() } catch (e: Exception) { null },
        subject = NotificationSubject(title = title, url = route?.let { "ghpro://route/$it" }, type = type),
        repository = Repo(name = full.substringAfterLast('/'), full_name = full),
        actorLogin = actorLogin,
        actorAvatarUrl = actorAvatarUrl,
        ownerAvatarUrl = ownerAvatarUrl
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NotificationsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf(UiCache.notifAll) }
    val firstSnap = UiCache.notifSnaps[all]
    var list by remember { mutableStateOf<List<Notification>>(firstSnap?.list ?: emptyList()) }
    var loading by remember { mutableStateOf(firstSnap == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmClearAll by remember { mutableStateOf(false) }
    // 批量删除会在本机永久隐藏（刷新、重进都不会回来），先确认
    var confirmClearSel by remember { mutableStateOf(false) }
    var clockMs by remember { mutableStateOf(System.currentTimeMillis()) }
    val snackbar = remember { SnackbarHostState() }
    val listState = rememberLazyListState(firstSnap?.index ?: 0, firstSnap?.offset ?: 0)
    val showTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40 } }
    val tick by com.luogen.ghpro.data.Bus.tick.collectAsState()

    // “刚刚 / X 分钟前 / 今天 HH:mm”必须随时间自己走；跨过午夜后自动变成“昨天 HH:mm”。
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000L)
            clockMs = System.currentTimeMillis()
        }
    }

    fun localAsNotifications(includeRead: Boolean = false): List<Notification> =
        Cfg.localNotices.map { it.asNotification() }.filter { includeRead || it.unread }

    fun savePos() {
        UiCache.notifAll = all
        UiCache.notifSnaps[all] = NotifSnap(list, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
    }

    fun notificationTime(n: Notification): Long {
        if (n.id.startsWith("local:")) {
            return Cfg.localNotices.firstOrNull { it.id == n.id }?.time ?: 0L
        }
        val raw = n.updated_at ?: return 0L
        return runCatching { java.time.Instant.parse(raw).toEpochMilli() }.getOrDefault(0L)
    }

    /**
     * 所有入口都走这里：
     * 1) 已清掉的 id 永久过滤；
     * 2) 设了自动清理小时数时，超时的远端 id 写入永久隐藏，超时的本地动态直接从 Cfg 删除；
     * 3) 本地动态已删除的，即使旧快照里还有，也不再显示。
     */
    fun prune(raw: List<Notification>): List<Notification> {
        val hours = Cfg.notifAutoClearHours
        if (hours > 0) {
            val cutoff = System.currentTimeMillis() - hours.toLong() * 3_600_000L
            val expiredRemote = raw.filter {
                !it.id.startsWith("local:") && notificationTime(it).let { t -> t > 0L && t < cutoff }
            }.map { it.id }
            if (expiredRemote.isNotEmpty()) Cfg.notifHiddenIds = Cfg.notifHiddenIds + expiredRemote
            val keepLocal = Cfg.localNotices.filter { it.time >= cutoff }
            if (keepLocal.size != Cfg.localNotices.size) Cfg.localNotices = keepLocal
        }
        val hidden = Cfg.notifHiddenIds
        val clearAt = Cfg.notifClearAt
        val localIds = Cfg.localNotices.map { it.id }.toSet()
        return raw.filter { n ->
            val notCleared = clearAt <= 0L || notificationTime(n) > clearAt
            n.id !in hidden && notCleared && (!n.id.startsWith("local:") || n.id in localIds)
        }
    }

    fun visiblyHide(ids: Collection<String>) {
        val remote = ids.filterNot { it.startsWith("local:") }.toSet()
        if (remote.isNotEmpty()) Cfg.notifHiddenIds = Cfg.notifHiddenIds + remote
        val local = ids.filter { it.startsWith("local:") }.toSet()
        if (local.isNotEmpty()) Cfg.localNotices = Cfg.localNotices.filterNot { it.id in local }
    }

    /** 退出选择模式：不管是长按进来的，还是点“选择”进来的，都回到没出现复选框的状态。 */
    fun exitSelecting() {
        selecting = false
        selected = emptySet()
        snackbar.currentSnackbarData?.dismiss()
    }

    fun clearOne(n: Notification) {
        visiblyHide(listOf(n.id))
        list = list.filterNot { it.id == n.id }
        selected = selected - n.id
        savePos()
        scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_2fefa15d13)) }
    }

    fun clearSelected() {
        val ids = selected
        if (ids.isEmpty()) return
        visiblyHide(ids)
        list = list.filterNot { it.id in ids }
        exitSelecting()
        savePos()
        scope.launch { snackbar.showSnackbar(Res.t(R.string.dyn_925a97440c, ids.size)) }
    }

    /** 立即进入选择模式：长按某条时直接把这一条勾上；只切 UI，不等待网络。 */
    fun enterSelecting(first: Notification? = null) {
        selected = first?.let { setOf(it.id) } ?: emptySet()
        selecting = true
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        // 长按已经进入选择模式，不再用底部提示条挡住列表；勾选框和顶部“已选 N 条”就是反馈。
        snackbar.currentSnackbarData?.dismiss()
    }

    fun toggleSelected(n: Notification) {
        if (n.id in selected) {
            // 取消勾选最后一条，直接退出选择模式，不留下一个只剩复选框的空状态。
            if (selected.size <= 1) exitSelecting()
            else selected = selected - n.id
        } else {
            selected = selected + n.id
        }
    }

    /** 长按任意通知进入选择；已经在选择模式时，长按等同于再勾上这一条。 */
    fun longPressNotification(n: Notification) {
        if (!selecting) {
            enterSelecting(n)
        } else {
            selected = selected + n.id
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    /** 单击通知：普通模式打开详情；选择模式只切换勾选，不跳页。 */
    fun clickNotification(n: Notification) {
        if (selecting) {
            toggleSelected(n)
            return
        }
        // 先把当前位置存下来，再从“全部”点进某条：返回后仍是全部页签 + 原位置
        savePos()
        Cfg.notifReadIds = Cfg.notifReadIds + n.id
        if (all) {
            list = list.map { if (it.id == n.id) it.copy(unread = false) else it }
        } else {
            // 未读页签：点过就立即从“未读”列表消失，返回时也不会又冒出来
            list = list.filter { it.id != n.id }
        }
        UiCache.notifSnaps[all] = NotifSnap(list, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        if (!n.id.startsWith("local:")) {
            scope.launch { runCatching { Api.markThreadRead(n.id) } }
        }
        val url = n.subject?.url ?: ""
        val repo = n.repository?.full_name ?: ""
        val target = notificationTarget(n)
        if (target != null) nav.navigate(target)
        else if (repo.isNotBlank()) nav.navigate("repo/$repo")
        else openUrl(ctx, url)
    }

    /**
     * 全部标记为已读必须“先变 UI、后同步服务端”。
     * 旧实现先 await Api.markAllRead()，网络慢时用户点 3~4 次都看不到变化；
     * 这里先写本机已读掩码并立刻清空未读页签，再在后台同步 GitHub。
     */
    fun markAllReadNow() {
        val targets = list.filter { it.unread }
        if (targets.isEmpty()) {
            scope.launch {
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(Res.t(R.string.csv_d2b0ae8e9b))
            }
            return
        }
        val ids = targets.map { it.id }.toSet()
        Cfg.notifReadIds = Cfg.notifReadIds + ids

        // 当前页签立即变成已读/清空，不等网络。
        if (all) {
            list = list.map { if (it.id in ids) it.copy(unread = false) else it }
            UiCache.notifSnaps[false] = NotifSnap(emptyList(), 0, 0)
        } else {
            list = emptyList()
            UiCache.notifSnaps[false] = NotifSnap(emptyList(), 0, 0)
            UiCache.notifSnaps[true]?.let { snap ->
                UiCache.notifSnaps[true] = snap.copy(
                    list = snap.list.map { if (it.id in ids) it.copy(unread = false) else it }
                )
            }
        }
        savePos()
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            snackbar.showSnackbar(Res.t(R.string.csv_2746f92305))
        }
        scope.launch {
            try {
                Api.markAllRead()
            } catch (e: Exception) {
                // 本机已经读掉，不把列表退回“未读”让用户又点一次；只提示服务端没同步上。
                snackbar.currentSnackbarData?.dismiss()
                snackbar.showSnackbar(Res.t(R.string.dyn_bb5ed7f1a0, e.message))
            }
        }
    }

    /** 选择模式顶部“全选/取消全选”；只对当前页签的可见通知生效。 */
    fun selectVisible() {
        val visible = list.map { it.id }.toSet()
        if (visible.isEmpty()) { exitSelecting(); return }
        // 点“取消全选”把最后一条也取消后，同样直接退出选择模式。
        if (visible.all { it in selected }) exitSelecting() else selected = visible
    }

    fun clearAll() {
        // 用“清除时刻”作为分水岭：比这一刻旧的远端/本地通知永久隐藏，之后的新通知照常出现。
        // 不依赖服务端分页，不会只清掉当前页；也不会因为离开页面导致清不干净。
        val now = System.currentTimeMillis()
        Cfg.notifClearAt = now
        Cfg.localNotices = emptyList()
        list = emptyList()
        selected = emptySet()
        selecting = false
        UiCache.notifAll = all
        UiCache.notifSnaps[all] = NotifSnap(emptyList(), 0, 0)
        UiCache.notifSnaps[!all] = NotifSnap(emptyList(), 0, 0)
        scope.launch {
            runCatching { listState.scrollToItem(0) }
            snackbar.showSnackbar(Res.t(R.string.csv_4c0d66812a))
        }
    }

    suspend fun load(showLoading: Boolean = true, silent: Boolean = false) {
        if (showLoading) loading = true
        try {
            val data = Api.notifications(all)
            // 本地已读掩码：服务端还没同步时也不让已读通知回到“未读”
            val read = Cfg.notifReadIds
            val masked = data.map { if (it.id in read) it.copy(unread = false) else it }
            val locals = localAsNotifications(all)
            list = prune(if (all) locals + masked else locals + masked.filter { it.unread })
            // 本地动态转换时可能没带仓库头像：按需补拉仓库详情回填头像，最多 10 个仓库，不阻塞首屏。
            list = fillAvatars(list)
            error = null
            UiCache.notifAll = all
            UiCache.notifSnaps[all] = NotifSnap(list, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            val locals = localAsNotifications(all)
            if (list.isEmpty()) list = prune(locals)
            // 后台轮询失败时保留已有通知；只有页面真的没内容才报错。
            error = if (!silent || list.isEmpty()) {
                if (locals.isEmpty()) e.message else null
            } else null
        }
        loading = false
    }

    // 进入页面 / 切“未读、全部”时优先恢复上次快照；有快照就绝不重新请求，也不会跳回顶部
    LaunchedEffect(all) {
        UiCache.notifAll = all
        selecting = false
        selected = emptySet()
        val snap = UiCache.notifSnaps[all]
        if (snap != null) {
            // 快照里可能还没有刚产生的本地动态，先合并再显示，避免“后台通知了但通知页没有”。
            // 本机已读掩码也要重新套一遍，否则“全部已读”后切到全部页签又会看到旧未读标记。
            val read = Cfg.notifReadIds
            val locals = localAsNotifications(all)
            val remote = snap.list.filter { !it.id.startsWith("local:") }
                .map { if (it.id in read) it.copy(unread = false) else it }
            val merged = locals + remote
            list = prune(if (all) merged else merged.filter { it.unread })
            error = null
            loading = false
            if (snap.index > 0 || snap.offset > 0) listState.scrollToItem(snap.index, snap.offset)
            // 快照秒开，但通知必须继续追最新；后台刷新不闪 loading。
            load(showLoading = false, silent = true)
        } else {
            list = emptyList()
            load(true)
        }
    }
    // 通知页停留时每 5 秒真实拉一次远端；本地动态仍由 Bus.tick 立即合并。
    LaunchedEffect(all) {
        while (isActive) {
            delay(1_000L)
            if (!loading) load(showLoading = false, silent = true)
        }
    }
    DisposableEffect(all) {
        val tab = all
        onDispose {
            // 必须用离开时的 tab 保存；不能用可变状态 all，否则切页时会把旧列表存进新页签
            UiCache.notifSnaps[tab] = NotifSnap(list, listState.firstVisibleItemIndex, listState.firstVisibleItemScrollOffset)
        }
    }
    LaunchedEffect(tick) {
        if (tick <= 0) return@LaunchedEffect
        val locals = localAsNotifications(all)
        val remote = list.filter { !it.id.startsWith("local:") }
        val merged = locals + remote
        list = prune(if (all) merged else merged.filter { it.unread })
    }

    BackHandler(enabled = selecting) { exitSelecting() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Text(if (selecting) Res.t(R.string.dyn_74f42e58f1, selected.size) else if (all) Res.t(R.string.csv_03a3780679) else Res.t(R.string.csv_dbaa66b4ac), fontSize = 15.sp)
                },
                navigationIcon = {
                    IconButton({
                        if (selecting) exitSelecting()
                        else { savePos(); nav.popBackStackSafe() }
                    }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) }
                },
                actions = {
                    if (selecting) {
                        TextButton(
                            enabled = list.isNotEmpty(),
                            onClick = { selectVisible() }
                        ) {
                            Text(if (selected.size == list.size && list.isNotEmpty()) Res.t(R.string.csv_a04144e4d7) else Res.t(R.string.csv_66eeacd93a), fontSize = 12.sp)
                        }
                        TextButton(
                            enabled = selected.isNotEmpty(),
                            onClick = { confirmClearSel = true }
                        ) { Text(Res.t(R.string.csv_4fd80c0cae), fontSize = 12.sp, color = GH.red) }
                        IconButton({ exitSelecting() }) {
                            Icon(Icons.Filled.Close, Res.t(R.string.csv_9b2e1da0e2))
                        }
                    } else {
                        IconButton({ scope.launch { load(true) } }) { Icon(Icons.Filled.Refresh, Res.t(R.string.csv_2b7fb459c0)) }
                        IconButton({ enterSelecting() }, enabled = list.isNotEmpty()) {
                            Icon(Icons.Filled.Check, Res.t(R.string.csv_a1f1098d34))
                        }
                        IconButton({ confirmClearAll = true }) { Icon(Icons.Filled.Delete, Res.t(R.string.csv_5f78e4bcfc)) }
                        IconButton({ markAllReadNow() }) { Icon(Icons.Filled.DoneAll, Res.t(R.string.csv_120a0467e0)) }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        },
        floatingActionButton = {
            if (showTop) SmallFab { scope.launch { listState.animateScrollToItem(0) } }
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = !all, onClick = { all = false }, label = { Text(Res.t(R.string.csv_894a101ee3), fontSize = 11.sp) })
                Spacer(Modifier.width(6.dp))
                FilterChip(selected = all, onClick = { all = true }, label = { Text(Res.t(R.string.csv_a8b0c20416), fontSize = 11.sp) })
                Spacer(Modifier.weight(1f))
                Text(if (all) Res.t(R.string.dyn_7c57b61895, list.size) else Res.t(R.string.notif_unread_count, list.count { it.unread }, list.size),
                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            when {
                loading -> LoadingBox()
                error != null -> ErrorBox(error) { scope.launch { load(true) } }
                list.isEmpty() -> EmptyBox(Res.t(R.string.csv_e9555995e0))
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(list, key = { it.id }) { n ->
                        Row(
                            Modifier.fillMaxWidth()
                                .background(if (n.unread) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.background)
                                .combinedClickable(
                                    onClick = { clickNotification(n) },
                                    onLongClick = { longPressNotification(n) }
                                ).padding(14.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            val fullName = n.repository?.full_name ?: ""
                            val cachedOwner = if (fullName.isNotBlank()) UiCache.repoData[fullName]?.owner?.avatar_url else null
                            val repoAvatar = n.ownerAvatarUrl ?: n.repository?.owner?.avatar_url ?: cachedOwner
                            val repoName = n.repository?.full_name ?: n.repository?.name ?: ""
                            val actorAvatar = n.actorAvatarUrl
                            val actorName = n.actorLogin
                            if (selecting) {
                                Checkbox(
                                    checked = n.id in selected,
                                    onCheckedChange = { toggleSelected(n) }
                                )
                                Spacer(Modifier.width(6.dp))
                            }
                            // 左侧头像：事件类显示操作者（点 Star / 复刻 / 关注的人）；其余回退仓库头像。
                            Avatar(actorAvatar ?: repoAvatar, size = 40, name = actorName ?: repoName)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TinyTag(
                                        when (n.subject?.type) {
                                            "Issue" -> Res.t(R.string.csv_7610aba076)
                                            "PullRequest" -> Res.t(R.string.csv_42eebd7c9d)
                                            "Discussion" -> Res.t(R.string.csv_da86ae7e75)
                                            "Release" -> Res.t(R.string.csv_e74989eb5c)
                                            "WorkflowRun" -> Res.t(R.string.csv_228526dc65)
                                            "Commit" -> Res.t(R.string.csv_939d5345ad)
                                            else -> n.subject?.type ?: Res.t(R.string.csv_5660bcd256)
                                        },
                                        color = if (n.unread) GH.blue else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(n.subject?.title ?: "", fontSize = 12.sp, fontWeight = if (n.unread) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    if (n.unread) Box(Modifier.size(7.dp).background(GH.blue, androidx.compose.foundation.shape.CircleShape))
                                }
                                Spacer(Modifier.height(3.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    val repo = n.repository?.full_name ?: ""
                                    Text(
                                        listOfNotNull(repo.takeIf { it.isNotBlank() }, reasonCn(n.reason).takeIf { it.isNotBlank() })
                                            .joinToString(" · "),
                                        fontSize = 10.sp,
                                        color = if (repo.isNotBlank()) GH.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).then(
                                            if (repo.isBlank() || selecting) Modifier
                                            else Modifier.combinedClickable(
                                                onClick = {
                                                    // 单独点仓库名只进仓库首页；点其他区域仍然进具体议题/PR/提交。
                                                    savePos()
                                                    nav.navigate("repo/$repo")
                                                },
                                                onLongClick = { longPressNotification(n) }
                                            )
                                        )
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        notifTime(n.updated_at, clockMs),
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                            // 右侧头像：被操作的仓库（组织）图标；Follow 这类无仓库的通知不显示。
                            if (!selecting) {
                                if (!repoAvatar.isNullOrBlank()) {
                                    Avatar(repoAvatar, size = 36, name = repoName)
                                    Spacer(Modifier.width(6.dp))
                                }
                                IconButton({ clearOne(n) }, Modifier.size(32.dp)) {
                                    Icon(Icons.Filled.Delete, Res.t(R.string.csv_059f24d28c), Modifier.size(17.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                        Divider1()
                    }
                }
            }
        }
    }

    if (confirmClearSel) {
        AlertDialog(
            onDismissRequest = { confirmClearSel = false },
            title = { Text(Res.t(R.string.notif_clear_sel_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.notif_clear_sel_text, selected.size), fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = { confirmClearSel = false; clearSelected() }) {
                    Text(Res.t(R.string.csv_631cd22018), color = GH.red)
                }
            },
            dismissButton = { TextButton({ confirmClearSel = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    if (confirmClearAll) {
        AlertDialog(
            onDismissRequest = { confirmClearAll = false },
            title = { Text(Res.t(R.string.csv_d9efd87fd1), fontSize = 15.sp) },
            text = {
                Text(Res.t(R.string.csv_42602884a1), fontSize = 12.sp)
            },
            confirmButton = {
                TextButton({
                    confirmClearAll = false
                    clearAll()
                }) { Text(Res.t(R.string.csv_277f78a8a0), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmClearAll = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}

/** 通知列表点击：发行版/提交/工作流/讨论/议题/PR 都直接到详情，不再只回仓库首页。 */
private fun notificationTarget(n: Notification): String? {
    val repo = n.repository?.full_name ?: return null
    val url = n.subject?.url ?: return "repo/$repo"
    if (url.startsWith("ghpro://route/")) return url.removePrefix("ghpro://route/")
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
    return "repo/$repo"
}

/** 对缺仓库头像的通知，补拉仓库详情回填 owner 头像；结果写入仓库缓存，避免重复请求。 */
private suspend fun fillAvatars(items: List<Notification>): List<Notification> {
    val missing = items.filter {
        it.ownerAvatarUrl.isNullOrBlank() && it.repository?.owner?.avatar_url.isNullOrBlank()
    }.mapNotNull { it.repository?.full_name }.distinct().take(10)
    if (missing.isEmpty()) return items
    val avatars = HashMap<String, String?>()
    missing.forEach { full ->
        val p = full.split("/")
        if (p.size != 2) return@forEach
        runCatching { Api.repo(p[0], p[1]) }.getOrNull()?.let { repo ->
            UiCache.repoData[full] = repo
            avatars[full] = repo.owner?.avatar_url
        }
    }
    return items.map { n ->
        val full = n.repository?.full_name ?: return@map n
        val avatar = avatars[full] ?: return@map n
        n.copy(ownerAvatarUrl = avatar)
    }
}
