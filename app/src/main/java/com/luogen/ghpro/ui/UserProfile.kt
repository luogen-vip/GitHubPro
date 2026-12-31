package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.User
import com.luogen.ghpro.data.UserStatus
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserScreen(nav: NavController, login: String, initialPeople: Int = -1) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var u by remember { mutableStateOf(UiCache.userData[login]) }
    var repos by remember { mutableStateOf(UiCache.userRepos[login] ?: emptyList()) }
    var following by remember { mutableStateOf(UiCache.followOverride(login) ?: UiCache.userFollowing[login] ?: false) }
    var followJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var followSeq by remember { mutableStateOf(0) }
    var followPending by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(u == null) }
    var reposLoading by remember { mutableStateOf(repos.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(UiCache.userTab[login] ?: 0) }
    var peopleDialog by remember { mutableStateOf(if (initialPeople >= 0) initialPeople else 0) }
    var showPeople by remember { mutableStateOf(initialPeople >= 0) }
    var selectedEvent by remember { mutableStateOf<com.luogen.ghpro.data.GhEvent?>(null) }
    var showProfileDetail by remember(login) { mutableStateOf(false) }
    var people by remember { mutableStateOf<List<User>>(emptyList()) }
    var events by remember { mutableStateOf<List<com.luogen.ghpro.data.GhEvent>>(emptyList()) }
    var eventsLoading by remember { mutableStateOf(false) }
    var eventsFor by remember { mutableStateOf("") }
    var eventsError by remember { mutableStateOf<String?>(null) }
    var repoPage by remember { mutableStateOf(1) }
    var reposHasMore by remember { mutableStateOf(true) }
    var reposLoadingMore by remember { mutableStateOf(false) }
    val snackbar = remember { SnackbarHostState() }
    val isMe = Cfg.login == login
    val followVer by Bus.followPoke.collectAsState()
    val statusVer by Bus.statusPoke.collectAsState()
    var otherStatus by remember { mutableStateOf<UserStatus?>(null) }

    // 别人的状态是真实 GitHub 状态；开着主页时轮询，别人清除/修改后这里会自动更新。
    // 对方设为“仅组织可见”且当前账号不是该组织成员时，GitHub 返回 null，App 不会瞎猜。
    LaunchedEffect(login) {
        while (true) {
            runCatching { Api.userStatus(login) }.onSuccess { otherStatus = it }
            kotlinx.coroutines.delay(4_000L)
        }
    }

    suspend fun load() {
        try {
            // 用户资料、仓库列表、关注状态并发取；有缓存时页面先显示，网络回来再覆盖。
            coroutineScope {
                val userJob = async { Api.user(login) }
                val reposJob = async { Api.userRepos(login, 1, 60) }
                val followStateJob = async {
                    UiCache.followOverride(login)
                        ?: runCatching { Api.isFollowing(login) }.getOrDefault(false)
                }
                val freshUser = userJob.await()
                val freshRepos = reposJob.await()
                u = freshUser
                reposLoading = repos.isEmpty()
                repos = freshRepos.items
                repoPage = 1
                reposHasMore = freshRepos.hasNext
                following = followStateJob.await()
                freshUser?.let { UiCache.userData[login] = it }
                UiCache.userRepos[login] = repos
            }
            error = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
        reposLoading = false
        loading = false
    }
    LaunchedEffect(login) { load() }

    fun loadMoreRepos() {
        if (reposLoadingMore || !reposHasMore) return
        reposLoadingMore = true
        scope.launch {
            runCatching { Api.userRepos(login, repoPage + 1, 60) }
                .onSuccess { fresh ->
                    repos = (repos + fresh.items).distinctBy { it.id }
                    repoPage += 1
                    reposHasMore = fresh.hasNext
                    UiCache.userRepos[login] = repos
                }
            reposLoadingMore = false
        }
    }
    LaunchedEffect(followVer) {
        if (followVer > 0) {
            val local = UiCache.followOverride(login)
            if (local != null) following = local
            else following = runCatching { Api.isFollowing(login) }.getOrDefault(following)
            runCatching { Api.user(login) }.onSuccess { fresh ->
                u = fresh
                UiCache.userData[login] = fresh
                if (isMe) UiCache.homeMe = fresh
            }
        }
    }
    // 关注者/正在关注是实时数字：别人关注/取关我、我关注/取关别人，页面开着也要自动更新。
    LaunchedEffect(login) {
        while (true) {
            kotlinx.coroutines.delay(2_000L)
            runCatching { Api.user(login) }.onSuccess { fresh ->
                u = fresh
                UiCache.userData[login] = fresh
                if (Cfg.login == login) UiCache.homeMe = fresh
            }
            // 仓库页签开着时，别人新建/改名的仓库也要跟上来；不闪 loading、不打断滚动。
            if (tab == 0 && !reposLoading) runCatching { Api.userRepos(login, 1, 60) }.onSuccess { fresh ->
                repos = fresh.items
                UiCache.userRepos[login] = fresh.items
            }
        }
    }
    LaunchedEffect(tab) { UiCache.userTab[login] = tab }
    fun loadEvents() {
        eventsLoading = true
        eventsError = null
        scope.launch {
            runCatching { Api.userEvents(login) }
                .onSuccess { events = it; eventsFor = login }
                .onFailure { eventsError = it.message ?: "" }
            eventsLoading = false
        }
    }
    LaunchedEffect(tab, login) {
        if (tab == 1 && eventsFor != login) loadEvents()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(login, fontSize = 15.sp) },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    IconButton({ showProfileDetail = true }, enabled = u != null) {
                        Icon(Icons.Filled.Info, Res.t(R.string.csv_d96ae29bc4))
                    }
                    IconButton({
                        val url = u?.html_url?.takeIf { it.isNotBlank() } ?: "https://github.com/$login"
                        copyText(ctx, url, Res.t(R.string.wv_link_copied))
                    }) { Icon(Icons.Filled.Link, Res.t(R.string.wv_copy_link)) }
                    IconButton({
                        val url = u?.html_url?.takeIf { it.isNotBlank() } ?: "https://github.com/$login"
                        shareUrl(ctx, login, url)
                    }) { Icon(Icons.Filled.Share, Res.t(R.string.wv_share)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                loading -> LoadingBox()
                error != null -> ErrorBox(error) { scope.launch { load() } }
                u != null -> {
                    val listState = rememberLazyListState(UiCache.userIndex[login] ?: 0)
                    val showTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40 } }
                    LaunchedEffect(listState) {
                        snapshotFlow { listState.firstVisibleItemIndex }
                            .distinctUntilChanged()
                            .collect { UiCache.userIndex[login] = it }
                    }
                    LaunchedEffect(listState) {
                        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index }
                            .distinctUntilChanged()
                            .collect { idx ->
                                if (tab == 0 && idx != null && repos.isNotEmpty() && idx >= repos.lastIndex - 3) loadMoreRepos()
                            }
                    }
                    Box(Modifier.fillMaxSize()) {
                    LazyColumn(Modifier.fillMaxSize(), state = listState) {
                        item {
                            Column(Modifier.fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface).padding(horizontal = 14.dp, vertical = 10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(u!!.avatar_url, 46)
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(u!!.name ?: u!!.login, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.clickable { showProfileDetail = true })
                                        Text("@" + u!!.login, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        u!!.bio?.takeIf { it.isNotBlank() }?.let {
                                            MdInlineText(
                                                text = it,
                                                style = TextStyle(fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurface),
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        val shownObj = remember(statusVer, isMe, otherStatus) {
                                            if (isMe) myStatusObj() else otherStatus
                                        }
                                        val shownStatus = shownObj?.let { statusLine(it) }
                                        if (!shownStatus.isNullOrBlank()) {
                                            Row(
                                                Modifier.padding(top = 2.dp).clickable { showProfileDetail = true },
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                StatusEmoji(shownObj?.emoji, 13.dp)
                                                Text(statusTextOnly(shownObj).orEmpty(), fontSize = 11.sp, color = GH.blue,
                                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.padding(start = 3.dp))
                                            }
                                        }
                                    }
                                    if (!isMe) OutlinedButton(onClick = {
                                        val target = !following
                                        following = target
                                        UiCache.setFollow(login, target)
                                        if (target) u?.let { UiCache.userFollowSnap[login] = it }
                                        u = u?.copy(followers = (u!!.followers + if (target) 1 else -1).coerceAtLeast(0))
                                        Toast.makeText(ctx, if (target) Res.t(R.string.csv_f4f38064f7) else Res.t(R.string.csv_82005836e8), Toast.LENGTH_SHORT).show()
                                        ++followSeq
                                        if (followJob?.isActive == true) {
                                            // 有请求在飞：点击已经立刻改了按钮/数字，这里只标记“回来后再同步最新状态”。
                                            followPending = true
                                        } else {
                                            followJob = Bus.actions.launch {
                                                var sent = following
                                                var sentSeq = followSeq
                                                try {
                                                    do {
                                                        followPending = false
                                                        kotlinx.coroutines.delay(250L)
                                                        sent = following
                                                        sentSeq = followSeq
                                                        Api.follow(login, sent)
                                                        // 请求期间又点了：不写旧结果，继续发送最新状态，保证 GitHub 最终状态正确。
                                                        if (sentSeq != followSeq || following != sent) {
                                                            followPending = true
                                                            continue
                                                        }
                                                        Cfg.markFollow(login, sent)
                                                        runCatching { Api.user(login) }.getOrNull()?.let { fresh ->
                                                            if (sentSeq == followSeq && following == sent) {
                                                                u = fresh
                                                                UiCache.userData[login] = fresh
                                                            }
                                                        }
                                                        runCatching { Api.me() }.getOrNull()?.let { my ->
                                                            if (sentSeq == followSeq) {
                                                                UiCache.homeMe = my
                                                                if (Cfg.login == login) UiCache.userData[login] = my
                                                            }
                                                        }
                                                        if (sentSeq == followSeq && following == sent) Bus.followChanged()
                                                        break
                                                    } while (followPending)
                                                } catch (e: Exception) {
                                                    if (sentSeq == followSeq && following == sent) {
                                                        following = !sent
                                                        UiCache.setFollow(login, !sent)
                                                        u = u?.copy(followers = (u!!.followers + if (!sent) 1 else -1).coerceAtLeast(0))
                                                        Toast.makeText(ctx, Res.t(R.string.dyn_83acaecf63, e.message), Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        }
                                    }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp)) {
                                        Text(if (following) Res.t(R.string.csv_f4f38064f7) else Res.t(R.string.csv_4c0a3ab48e), fontSize = 11.sp)
                                    }
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(Res.t(R.string.dyn_63d9883b9b, u!!.public_repos), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false, modifier = Modifier.clickable { tab = 0 })
                                    Text(Res.t(R.string.dyn_ca8cbc9333, u!!.followers), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false, modifier = Modifier.clickable { peopleDialog = 0; showPeople = true })
                                    Text(Res.t(R.string.dyn_9bc9b98070, u!!.following), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1, softWrap = false, modifier = Modifier.clickable { peopleDialog = 1; showPeople = true })
                                    Text(Res.t(R.string.csv_34e9d05799), fontSize = 11.sp, color = GH.blue,
                                        maxLines = 1, softWrap = false,
                                        modifier = Modifier.clickable { openExternalBrowser(ctx, u!!.html_url) })
                                    Text(Res.t(R.string.csv_d96ae29bc4), fontSize = 11.sp, color = GH.blue,
                                        maxLines = 1, softWrap = false,
                                        modifier = Modifier.clickable { showProfileDetail = true })
                                }
                                val extras = listOfNotNull(
                                    u!!.company?.takeIf { it.isNotBlank() }?.let { Res.t(R.string.dyn_75bf66411c, it) },
                                    u!!.location?.takeIf { it.isNotBlank() }?.let { Res.t(R.string.dyn_2f059af9f0, it) },
                                    u!!.blog?.takeIf { it.isNotBlank() }?.let { Res.t(R.string.dyn_b1b8f730bb, it) },
                                    Res.t(R.string.dyn_0438a9b57e, fullTime(u!!.created_at))
                                )
                                if (extras.isNotEmpty()) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(extras.joinToString("  ·  "), fontSize = 10.sp, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.clickable { showProfileDetail = true })
                                }
                            }
                            TabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surface) {
                                Tab(tab == 0, { tab = 0 }, text = { Text(Res.t(R.string.dyn_a7efb3c717, u!!.public_repos), fontSize = 12.sp) })
                                Tab(tab == 1, { tab = 1 }, text = { Text(Res.t(R.string.csv_b1ff04b5a4), fontSize = 12.sp) })
                            }
                        }
                        if (tab == 0) {
                            if (reposLoading && repos.isEmpty()) item { LoadingBox(Res.t(R.string.csv_56a19307a6)) }
                            items(repos, key = { it.id }) { r ->
                                RepoRow(r) { nav.navigate("repo/${r.owner?.login}/${r.name}") }
                                Divider1()
                            }
                            if (reposLoadingMore) item { LoadingBox() }
                            if (!reposLoading && repos.isEmpty()) item { EmptyBox(Res.t(R.string.csv_8ff50762ba)) }
                        } else {
                            if (eventsLoading) item { LoadingBox() }
                            else if (eventsError != null) item { ErrorBox(eventsError) { loadEvents() } }
                            else if (events.isEmpty()) item { EmptyBox(Res.t(R.string.csv_0a6d2cb2b5)) }
                            items(events, key = { it.id }) { e ->
                                Column(Modifier.fillMaxWidth().clickable { selectedEvent = e }.padding(14.dp)) {
                                    Text(eventTitle(e.type), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(e.repo?.full_name ?: Res.t(R.string.csv_043b3793f9), fontSize = 10.sp, color = GH.blue)
                                    Text(Res.t(R.string.dyn_f6b651cbf9, timeAgo(e.created_at)), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Divider1()
                            }
                        }
                    }
                    if (showTop) {
                        SmallFab(Modifier.align(Alignment.BottomEnd).padding(16.dp)) {
                            scope.launch { listState.animateScrollToItem(0) }
                        }
                    }
                    }
                }
            }
        }
    }

    if (showPeople) {
        var loadingPeople by remember { mutableStateOf(true) }
        var peopleLoadingMore by remember { mutableStateOf(false) }
        var peoplePage by remember { mutableStateOf(1) }
        var peopleHasMore by remember { mutableStateOf(false) }
        LaunchedEffect(peopleDialog, showPeople) {
            if (showPeople) {
                loadingPeople = true
                val pg = runCatching {
                    if (peopleDialog == 0) Api.followers(login, 1) else Api.following(login, 1)
                }.getOrNull()
                people = pg?.items.orEmpty()
                peopleHasMore = pg?.hasNext == true
                peoplePage = 1
                loadingPeople = false
            }
        }
        AlertDialog(
            onDismissRequest = { showPeople = false },
            title = { Text(if (peopleDialog == 0) Res.t(R.string.csv_17ecd48979) else Res.t(R.string.csv_bc354bf26e), fontSize = 15.sp) },
            text = {
                Box(Modifier.fillMaxWidth().heightIn(max = 400.dp)) {
                    when {
                        loadingPeople -> LoadingBox()
                        people.isEmpty() -> EmptyBox(Res.t(R.string.csv_f61f4cf6d0))
                        else -> LazyColumn(Modifier.fillMaxSize()) {
                            // 懒加载：只请求屏幕内可见的头像，避免一次并发几十张后全部退回字母头像。
                            items(people, key = { it.id }) { p ->
                                Row(Modifier.fillMaxWidth().clickable { showPeople = false; nav.navigate("user/${p.login}") }.padding(vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(p.avatar_url, 27, name = p.login)
                                    Spacer(Modifier.width(8.dp))
                                    Text(p.login, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f))
                                    if (isMe && peopleDialog == 1) {
                                        TextButton(onClick = {
                                            // 先让列表和数字立即变化，再真实提交；失败再回滚并提示。
                                            people = people.filter { it.id != p.id }
                                            UiCache.setFollow(p.login, false)
                                            u = u?.copy(following = (u!!.following - 1).coerceAtLeast(0))
                                            UiCache.userData[login] = u!!
                                            UiCache.homeMe = u
                                            Bus.followChanged()
                                            Toast.makeText(ctx, Res.t(R.string.dyn_734301ad96, p.login), Toast.LENGTH_SHORT).show()
                                            Bus.actions.launch {
                                                try { Api.follow(p.login, false); Cfg.markFollow(p.login, false) }
                                                catch (e: Exception) {
                                                    people = (people + p).distinctBy { it.id }
                                                    UiCache.setFollow(p.login, true)
                                                    UiCache.userFollowSnap[p.login] = p
                                                    u = u?.copy(following = (u!!.following + 1).coerceAtLeast(0))
                                                    UiCache.userData[login] = u!!
                                                    UiCache.homeMe = u
                                                    Bus.followChanged()
                                                    Toast.makeText(ctx, Res.t(R.string.dyn_ecf2febe3d, e.message), Toast.LENGTH_SHORT).show()
                                                }
                                            }
                                        }, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 1.dp)) {
                                            Text(Res.t(R.string.csv_92bdc8b15d), fontSize = 10.sp, color = GH.red)
                                        }
                                    }
                                }
                                Divider1()
                            }
                            if (peopleHasMore) item {
                                TextButton(enabled = !peopleLoadingMore, onClick = {
                                    peopleLoadingMore = true
                                    scope.launch {
                                        val pg = runCatching {
                                            if (peopleDialog == 0) Api.followers(login, peoplePage + 1) else Api.following(login, peoplePage + 1)
                                        }.getOrNull()
                                        if (pg != null) {
                                            people = people + pg.items
                                            peoplePage += 1
                                            peopleHasMore = pg.hasNext
                                        }
                                        peopleLoadingMore = false
                                    }
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (peopleLoadingMore) Res.t(R.string.csv_fb4ca1cf1b) else Res.t(R.string.csv_7728154995), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showPeople = false }) { Text(Res.t(R.string.csv_b15d91274e)) } }
        )
    }

    if (showProfileDetail && u != null) {
        val me = u!!
        val detailObj = remember(statusVer, isMe, otherStatus) {
            if (isMe) myStatusObj() else otherStatus
        }
        val detailStatus = detailObj?.let { statusLine(it) }
        val detailStatusText = statusTextOnly(detailObj).orEmpty()
        AlertDialog(
            onDismissRequest = { showProfileDetail = false },
            title = { Text(Res.t(R.string.csv_d96ae29bc4), fontSize = 15.sp) },
            text = {
                Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                    SelectionContainer {
                        Column(Modifier.fillMaxWidth()) {
                            ProfileDetailRow(Res.t(R.string.csv_819767ada1), me.login)
                            ProfileDetailRow(Res.t(R.string.csv_23eb0e6024), me.name?.takeIf { it.isNotBlank() } ?: Res.t(R.string.csv_5c6881399f))
                            me.bio?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_e05dce83e5), it) }
                            detailStatus?.takeIf { it.isNotBlank() }?.let {
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(Res.t(R.string.csv_3fea7ca76c), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(76.dp))
                                    StatusEmoji(detailObj?.emoji, 14.dp)
                                    Text(detailStatusText, fontSize = 12.sp, modifier = Modifier.padding(start = 3.dp))
                                }
                            }
                            me.company?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_41716f87c3), it) }
                            me.location?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_d4d2a66820), it) }
                            me.blog?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_c50d13646e), it) }
                            me.email?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_3bc5e602b2), it) }
                            me.twitter_username?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow("X / Twitter", "@$it") }
                            ProfileDetailRow(Res.t(R.string.csv_8653cd3dfc), fullTime(me.created_at))
                            ProfileDetailRow(Res.t(R.string.csv_c270fc6fc9), Res.t(R.string.dyn_844440e11e, me.public_repos))
                            ProfileDetailRow("Gist", Res.t(R.string.dyn_db7847fea0, me.public_gists))
                            ProfileDetailRow(Res.t(R.string.csv_17ecd48979), "${me.followers}")
                            ProfileDetailRow(Res.t(R.string.csv_bc354bf26e), "${me.following}")
                            me.html_url?.takeIf { it.isNotBlank() }?.let { ProfileDetailRow(Res.t(R.string.csv_b04ec75cde), it) }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showProfileDetail = false }) { Text(Res.t(R.string.csv_b15d91274e)) } }
        )
    }

    selectedEvent?.let { ev ->
        EventDetailDialog(ev, onOpenRepo = { full ->
            selectedEvent = null
            runCatching { nav.navigate("repo/$full") }.onFailure {
                Toast.makeText(ctx, Res.t(R.string.dyn_20472871f6, it.message), Toast.LENGTH_SHORT).show()
            }
        }, onClose = { selectedEvent = null })
    }
}


@Composable
private fun ProfileDetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(76.dp))
        Text(value, fontSize = 12.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun EventDetailDialog(
    e: com.luogen.ghpro.data.GhEvent,
    onOpenRepo: (String) -> Unit,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    val full = e.repo?.full_name ?: ""
    val details = eventDetails(e)
    val external = eventExternalUrl(e)
    val json = runCatching {
        com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(e.payload ?: emptyMap<String, Any>())
    }.getOrDefault("")
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(Res.t(R.string.csv_4a830cdbea), fontSize = 15.sp) },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                Text(eventTitle(e.type), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("${if (full.isNotBlank()) full else Res.t(R.string.csv_043b3793f9)} · ${timeAgo(e.created_at)}",
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                if (details.isEmpty()) {
                    Text(Res.t(R.string.csv_ad151b97f8),
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    details.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                            Text(k, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
                            Text(v, fontSize = 11.sp, modifier = Modifier.weight(1f))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(Res.t(R.string.csv_f25c9fd285), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                SelectionContainer {
                    Text(json.take(8000), fontSize = 9.sp, fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (json.length > 8000) Text(Res.t(R.string.csv_62fbd5f048), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(enabled = full.isNotBlank(), onClick = { onOpenRepo(full) }) { Text(Res.t(R.string.csv_6c8c045c59)) }
        },
        dismissButton = {
            Row {
                if (external != null) TextButton(onClick = { openUrl(ctx, external); onClose() }) { Text(Res.t(R.string.csv_4ef654c58b), fontSize = 12.sp) }
                TextButton(onClick = onClose) { Text(Res.t(R.string.csv_b15d91274e)) }
            }
        }
    )
}

private fun eventTitle(type: String?): String = when (type) {
    "PushEvent" -> Res.t(R.string.csv_0c7a9dc7af)
    "CreateEvent" -> Res.t(R.string.csv_ff40a42440)
    "IssuesEvent" -> Res.t(R.string.csv_bfc99a5d5c)
    "PullRequestEvent" -> Res.t(R.string.csv_381e256c19)
    "PullRequestReviewEvent" -> Res.t(R.string.csv_040de08aa2)
    "PullRequestReviewCommentEvent" -> Res.t(R.string.csv_a943b4cbae)
    "WatchEvent" -> Res.t(R.string.csv_db0af9ed61)
    "ForkEvent" -> Res.t(R.string.csv_38e1414590)
    "ReleaseEvent" -> Res.t(R.string.csv_83fda10671)
    "IssueCommentEvent" -> Res.t(R.string.csv_8db9fec2cf)
    "DeleteEvent" -> Res.t(R.string.csv_607b1aa15b)
    "MemberEvent" -> Res.t(R.string.csv_ca89c643bd)
    "PublicEvent" -> Res.t(R.string.csv_95336760fb)
    "CommitCommentEvent" -> Res.t(R.string.csv_59456b7514)
    else -> type ?: Res.t(R.string.csv_b1ff04b5a4)
}

private fun payloadMap(p: Any?): Map<String, Any?>? =
    (p as? Map<*, *>)?.entries?.associate { (it.key?.toString() ?: "") to it.value }

private fun nestedMap(m: Map<String, Any?>?, key: String): Map<String, Any?>? =
    payloadMap(m?.get(key))

private fun valueText(v: Any?): String? = when (v) {
    null -> null
    is String -> v.takeIf { it.isNotBlank() }
    is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
    is Number, is Boolean -> v.toString()
    else -> null
}

private fun payloadString(m: Map<String, Any?>?, key: String): String? = valueText(m?.get(key))

private fun actionCn(action: String?): String = when (action) {
    "opened" -> Res.t(R.string.csv_d7098f5050)
    "closed" -> Res.t(R.string.csv_b15d91274e)
    "reopened" -> Res.t(R.string.csv_72db77a071)
    "labeled" -> Res.t(R.string.csv_736eaaaec5)
    "unlabeled" -> Res.t(R.string.csv_0fc61d536b)
    "assigned" -> Res.t(R.string.csv_27957f8402)
    "unassigned" -> Res.t(R.string.csv_ea2271e3a3)
    "edited" -> Res.t(R.string.csv_95b351c862)
    "created" -> Res.t(R.string.csv_d9ac9228e8)
    "deleted" -> Res.t(R.string.csv_2f4aaddde3)
    "merged" -> Res.t(R.string.csv_bd81577a6f)
    "synchronize" -> Res.t(R.string.csv_228294a89c)
    "review_requested" -> Res.t(R.string.csv_2d1d2eced9)
    "submitted" -> Res.t(R.string.csv_9c0f4dda85)
    "published" -> Res.t(R.string.csv_83611abd5f)
    else -> action ?: Res.t(R.string.csv_32ac152be1)
}

private fun eventDetails(e: com.luogen.ghpro.data.GhEvent): List<Pair<String, String>> {
    val root = payloadMap(e.payload) ?: return emptyList()
    val out = ArrayList<Pair<String, String>>()
    val action = payloadString(root, "action")
    if (action != null) out.add(Res.t(R.string.csv_2b6bc0f293) to actionCn(action))
    val issue = nestedMap(root, "issue")
    if (issue != null) {
        val title = payloadString(issue, "title")
        val num = payloadString(issue, "number")
        if (title != null) out.add(Res.t(R.string.csv_7610aba076) to (if (num != null) "$title (#$num)" else title))
        payloadString(issue, "state")?.let { out.add(Res.t(R.string.csv_3fea7ca76c) to it) }
        payloadString(issue, "html_url")?.let { out.add(Res.t(R.string.csv_59a6f68a0c) to it) }
    }
    val pr = nestedMap(root, "pull_request")
    if (pr != null) {
        val title = payloadString(pr, "title")
        val num = payloadString(pr, "number")
        if (title != null) out.add(Res.t(R.string.csv_42eebd7c9d) to (if (num != null) "$title (#$num)" else title))
        payloadString(pr, "state")?.let { out.add(Res.t(R.string.csv_3fea7ca76c) to it) }
        valueText(pr["merged"])?.let { out.add(Res.t(R.string.csv_1b613d3159) to if (it == "true") Res.t(R.string.csv_0a60ac8f02) else Res.t(R.string.csv_c9744f45e7)) }
        payloadString(pr, "html_url")?.let { out.add(Res.t(R.string.csv_58b0f08468) to it) }
    }
    val comment = nestedMap(root, "comment")
    if (comment != null) {
        payloadString(comment, "body")?.let { out.add(Res.t(R.string.csv_0344849235) to it.take(300)) }
        payloadString(comment, "html_url")?.let { out.add(Res.t(R.string.csv_84a3a7a018) to it) }
    }
    val release = nestedMap(root, "release")
    if (release != null) {
        payloadString(release, "name")?.let { out.add(Res.t(R.string.csv_e74989eb5c) to it) }
        payloadString(release, "tag_name")?.let { out.add(Res.t(R.string.csv_14d342362f) to it) }
        payloadString(release, "html_url")?.let { out.add(Res.t(R.string.csv_0fc4b3b5d0) to it) }
    }
    val forkee = nestedMap(root, "forkee")
    if (forkee != null) payloadString(forkee, "full_name")?.let { out.add(Res.t(R.string.csv_12020e7aeb) to it) }
    val label = nestedMap(root, "label")
    if (label != null) payloadString(label, "name")?.let { out.add(Res.t(R.string.csv_14d342362f) to it) }
    val assignee = nestedMap(root, "assignee")
    if (assignee != null) payloadString(assignee, "login")?.let { out.add(Res.t(R.string.csv_db22437a07) to it) }
    val review = nestedMap(root, "review")
    if (review != null) payloadString(review, "state")?.let { out.add(Res.t(R.string.csv_d7f894f017) to it) }
    payloadString(root, "ref")?.let { out.add(Res.t(R.string.csv_e4d1fff6fa) to it) }
    payloadString(root, "ref_type")?.let { out.add(Res.t(R.string.csv_7df6e743c2) to it) }
    val commits = root["commits"]
    if (commits is List<*>) {
        out.add(Res.t(R.string.csv_94999457c5) to commits.size.toString())
        val first = payloadMap(commits.firstOrNull())
        payloadString(first, "message")?.let { msg ->
            out.add(Res.t(R.string.csv_93f959ef1b) to (msg.lineSequence().firstOrNull()?.take(200) ?: msg.take(200)))
        }
        payloadString(first, "sha")?.let { out.add(Res.t(R.string.csv_b9347efbeb) to it) }
    }
    payloadString(root, "size_distinct")?.let { out.add(Res.t(R.string.csv_3d8494de11) to it) }
    if (out.isEmpty()) out.add(Res.t(R.string.csv_226b091218) to (e.type ?: Res.t(R.string.csv_b1ff04b5a4)))
    return out
}

private fun eventExternalUrl(e: com.luogen.ghpro.data.GhEvent): String? {
    val root = payloadMap(e.payload)
    for (key in listOf("issue", "pull_request", "release", "comment", "review")) {
        nestedMap(root, key)?.let { payloadString(it, "html_url") }?.let { return it }
    }
    nestedMap(root, "forkee")?.let { payloadString(it, "html_url") }?.let { return it }
    return e.repo?.html_url
}
