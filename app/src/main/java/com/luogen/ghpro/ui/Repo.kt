package com.luogen.ghpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import androidx.navigation.NavController
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.ApiException
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Favorites
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.TranslateApi
import com.luogen.ghpro.data.Page
import com.luogen.ghpro.data.User
import com.luogen.ghpro.download.Downloader
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoScreen(nav: NavController, owner: String, name: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = "$owner/$name"
    var repo by remember { mutableStateOf(UiCache.repoData[key]) }
    var languages by remember { mutableStateOf(UiCache.repoLangs[key] ?: emptyMap()) }
    var starred by remember { mutableStateOf(UiCache.repoStarred[key] ?: Cfg.isStarredCached(key)) }
    var starSeq by remember { mutableStateOf(0) }
    var watchSeq by remember { mutableStateOf(0) }
    var watchJob by remember { mutableStateOf<Job?>(null) }
    var watchPending by remember { mutableStateOf(false) }
    var statPending by remember { mutableStateOf(0) }
    var starReady by remember { mutableStateOf(true) }
    var watching by remember { mutableStateOf(UiCache.repoWatchOverride(key) ?: UiCache.repoWatching[key] ?: false) }
    var favSaved by remember { mutableStateOf(Favorites.isSaved(key)) }
    var showFavPicker by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(UiCache.repoData[key] == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var tab by remember { mutableStateOf(UiCache.repoTab[key] ?: 0) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var latestReleaseAt by remember { mutableStateOf<String?>(null) }
    var refreshSeq by remember { mutableStateOf(0) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var peopleDialog by rememberSaveable { mutableStateOf(-1) }
    var showDesc by rememberSaveable { mutableStateOf(false) }  // 0 star 1 fork 2 watch 3 contributors
    var msg by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var lastToast by remember { mutableStateOf<Toast?>(null) }
    fun quickToast(msg: String) {
        lastToast?.cancel()
        lastToast = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).also { it.show() }
    }

    suspend fun load(silent: Boolean = false) {
        try {
            // 仓库本体、Star、订阅、语言、最近发布互不依赖，并发拉取；
            // 仓库本体一回来就先渲染，其余状态随后同帧补上，不再一项一项排队。
            coroutineScope {
                val repoJob = async { Api.repo(owner, name) }
                val starJob = async { runCatching { Api.isStarred(owner, name) }.getOrNull() }
                val watchStateJob = async { runCatching { Api.isWatching(owner, name) }.getOrNull() }
                val langJob = async { runCatching { Api.languages(owner, name) }.getOrNull() }
                val releaseJob = async { Api.latestRelease(owner, name)?.published_at }

                val r = repoJob.await()
                repo = r
                UiCache.repoData[key] = r
                error = null
                loading = false

                starJob.await()?.let { st ->
                    starred = st
                    starReady = true
                    UiCache.repoStarred[key] = st
                    Cfg.setStarredCached(key, st)
                }
                watchStateJob.await()?.let { real ->
                    val local = UiCache.repoWatchOverride(key)
                    if (local == null) { watching = real; UiCache.repoWatching[key] = real }
                }
                langJob.await()?.let { languages = it; UiCache.repoLangs[key] = it }
                releaseJob.await()?.let { latestReleaseAt = it }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            if (!silent) error = when (e) {
                is ApiException -> when (e.code) {
                    401 -> Res.t(R.string.err_unauthorized)
                    403 -> Res.t(R.string.err_forbidden)
                    404 -> Res.t(R.string.err_not_found)
                    else -> e.message
                }
                else -> if (e.message?.contains("404") == true || e.message?.contains("Not Found", true) == true)
                    Res.t(R.string.err_not_found) else e.message
            }
        } finally { loading = false }
    }

    // 缓存先秒开，随后立刻后台核对最新；不再等 30 秒，也不再一项一项排队。
    LaunchedEffect(owner, name) {
        if (UiCache.repoData[key] == null) load()
        else {
            repo = UiCache.repoData[key]; loading = false
            scope.launch { load(silent = true) }
        }
    }
    LaunchedEffect(key) { IssueCounts.ensure(key) }
    LaunchedEffect(key) { favSaved = Favorites.isSaved(key) }
    LaunchedEffect(tab) { UiCache.repoTab[key] = tab }
    val issueVer by Bus.issuePoke.collectAsState()
    val issueLocalVer by Bus.issueLocalPoke.collectAsState()
    val repoVer by Bus.repoPoke.collectAsState()
    val watchVer by Bus.watchPoke.collectAsState()
    LaunchedEffect(watchVer) {
        if (watchVer > 0) {
            val local = UiCache.repoWatchOverride(key)
            if (local != null) {
                watching = local
            } else runCatching { Api.isWatching(owner, name) }.onSuccess {
                watching = it
                UiCache.repoWatching[key] = it
            }
        }
    }
    LaunchedEffect(issueVer, issueLocalVer, repoVer) {
        UiCache.repoData[key]?.let { repo = it }
    }
    // 仓库统计（Star/复刻/关注/议题）自动追最新，别人操作也能看到
    LaunchedEffect(owner, name) {
        while (isActive) {
            delay(2_000L)
            if (!loading && statPending == 0) runCatching {
                val fresh = Api.repo(owner, name)
                repo = fresh
                UiCache.repoData[key] = fresh
            }
        }
    }

    fun startZipDownload() {
        val r = repo ?: return
        val branch = r.default_branch ?: "main"
        val fname = "${r.name}-$branch.zip"
        downloading = fname
        Cfg.touchRepo(r.full_name)
        Toast.makeText(ctx, Res.t(R.string.csv_835ace8a4d), Toast.LENGTH_SHORT).show()
        Downloader.startDownload(ctx, "https://github.com/${r.full_name}/archive/refs/heads/$branch.zip", fname, token = Cfg.token,
            source = Res.t(R.string.csv_47415cb736), repo = r.full_name,
            onDone = { },
            onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
        downloading = null
    }
    if (showFavPicker) {
        FavPickerDialog(fullName = key, onDismiss = { showFavPicker = false }) { folderName ->
            showFavPicker = false
            favSaved = true
            quickToast(Res.t(R.string.dyn_dd6d8cc21f, folderName))
        }
    }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Text(owner, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton(onClick = { nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    IconButton(onClick = {
                        if (favSaved) {
                            Favorites.remove(key)
                            favSaved = false
                            quickToast(Res.t(R.string.csv_3a906c714a))
                        } else showFavPicker = true
                    }) { Icon(if (favSaved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                        Res.t(R.string.csv_ae336cd047), tint = if (favSaved) GH.yellow else MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (!starReady) {
                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                        }
                    } else IconButton(onClick = {
                        val base = UiCache.repoData[key] ?: repo ?: return@IconButton
                        val target = !starred
                        val seq = ++starSeq
                        starred = target
                        UiCache.repoStarred[key] = target
                        Cfg.setStarredCached(key, target)
                        val optimistic = base.copy(stargazers_count = (base.stargazers_count + if (target) 1 else -1).coerceAtLeast(0))
                        repo = optimistic
                        UiCache.repoData[key] = optimistic
                        if (UiCache.homeTab == 1) {
                            UiCache.homeRepos = if (target)
                                (UiCache.homeRepos.filter { it.full_name != key } + optimistic)
                            else UiCache.homeRepos.filter { it.full_name != key }
                            Bus.starChanged()
                        }
                        quickToast(if (target) Res.t(R.string.csv_bac18fbcdf) else Res.t(R.string.csv_ce6136f3be))
                        statPending++
                        Bus.actions.launch {
                            try {
                                delay(150L)
                                if (seq != starSeq) return@launch
                                runCatching { Api.star(owner, name, target) }
                                    .onSuccess {
                                        // Star 只影响收藏，不再偷偷把仓库加入监听；否则会收到没订阅过的仓库通知。
                                        Cfg.touchRepo(key)
                                    }
                                    .onFailure {
                                        if (seq == starSeq) {
                                            starred = !target; UiCache.repoStarred[key] = !target; Cfg.setStarredCached(key, !target)
                                            repo = base; UiCache.repoData[key] = base
                                            if (UiCache.homeTab == 1) {
                                                UiCache.homeRepos = if (target) UiCache.homeRepos.filter { it.full_name != key }
                                                                      else (UiCache.homeRepos.filter { it.full_name != key } + base)
                                                Bus.starChanged()
                                            }
                                            quickToast(Res.t(R.string.dyn_3c0649c5d2, it.message))
                                        }
                                    }
                            } finally { statPending = (statPending - 1).coerceAtLeast(0) }
                        }
                    }) { Icon(if (starred) Icons.Filled.Star else Icons.Filled.StarBorder, "Star", tint = GH.yellow) }
                    IconButton(onClick = {
                        val base = UiCache.repoData[key] ?: repo ?: return@IconButton
                        val target = !watching
                        ++watchSeq
                        watching = target
                        UiCache.setRepoWatch(key, target)
                        if (target) UiCache.repoWatchSnap[key] = base
                        val optimistic = base.copy(subscribers_count = (base.subscribers_count + if (target) 1 else -1).coerceAtLeast(0))
                        repo = optimistic
                        UiCache.repoData[key] = optimistic
                        quickToast(if (target) Res.t(R.string.csv_0e9025a914) else Res.t(R.string.csv_aea5d3623e))
                        // 已有一个请求在飞：只记下“还要再同步一次”，绝不并发发出两个方向相反的请求。
                        // 等当前请求回来后再发最新状态，GitHub 最终状态才不会反序。
                        if (watchJob?.isActive == true) {
                            watchPending = true
                            return@IconButton
                        }
                        statPending++
                        watchJob = Bus.actions.launch {
                            try {
                                do {
                                    watchPending = false
                                    delay(150L)
                                    val sent = watching
                                    val sentSeq = watchSeq
                                    val result = runCatching { Api.watch(owner, name, sent) }
                                    if (result.isFailure) {
                                        if (sentSeq == watchSeq && watching == sent) {
                                            watching = !sent
                                            UiCache.setRepoWatch(key, !sent)
                                            UiCache.repoWatchSnap[key] = base
                                            repo = base
                                            UiCache.repoData[key] = base
                                            quickToast(Res.t(R.string.dyn_a66919e370, result.exceptionOrNull()?.message))
                                        }
                                        break
                                    }
                                    // 请求期间又点了：不要把这笔旧结果写回去，立刻再同步最新一笔。
                                    if (sentSeq != watchSeq || watching != sent) {
                                        watchPending = true
                                        continue
                                    }
                                    Cfg.touchRepo(key)
                                    Cfg.markWatch(key, sent)
                                    UiCache.setRepoWatch(key, sent)
                                    if (!sent) Cfg.removeLocalNoticesForRepo(key)
                                    Bus.watchChanged()
                                    break
                                } while (watchPending)
                            } finally {
                                watchPending = false
                                statPending = (statPending - 1).coerceAtLeast(0)
                            }
                        }
                    }) { Icon(if (watching) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        if (watching) Res.t(R.string.csv_2bd73ad9ca) else Res.t(R.string.csv_f9d91f296b)) }
                    Box {
                        IconButton(onClick = { showMenu = true }) { Icon(Icons.Filled.MoreVert, Res.t(R.string.csv_0ec9eaf9c3)) }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_7dc4b624ea)) }, leadingIcon = { Icon(Icons.Filled.Refresh, null) }, onClick = {
                                showMenu = false
                                Api.invalidateGetCache()
                                Api.invalidateConditionalCache()
                                UiCache.repoData.remove(key); UiCache.repoRuns.remove(key); UiCache.repoIssues.remove(key)
                                UiCache.repoPulls.remove(key); UiCache.repoReleases.remove(key); UiCache.repoCommits.remove(key)
                                UiCache.codeListing.keys.filter { it.startsWith("$key|") }.forEach { UiCache.codeListing.remove(it) }
                                UiCache.fileContent.keys.filter { it.startsWith("$key|") }.forEach { UiCache.fileContent.remove(it) }
                                refreshSeq++
                                scope.launch { load(); Toast.makeText(ctx, Res.t(R.string.csv_ab175cad75), Toast.LENGTH_SHORT).show() }
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_1da479ee3f)) }, leadingIcon = { Icon(Icons.Filled.Extension, null) }, onClick = {
                                showMenu = false; nav.navigate("more/$owner/$name")
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_2d1c66bdf3)) }, leadingIcon = { Icon(Icons.Filled.Bookmark, null) }, onClick = {
                                showMenu = false; nav.navigate("subs")
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.wv_copy_link)) }, leadingIcon = { Icon(Icons.Filled.Link, null) }, onClick = {
                                showMenu = false
                                val u = repo?.html_url?.takeIf { it.isNotBlank() } ?: githubUrl(key)
                                copyText(ctx, u, Res.t(R.string.wv_link_copied))
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.wv_share)) }, leadingIcon = { Icon(Icons.Filled.Share, null) }, onClick = {
                                showMenu = false
                                val u = repo?.html_url?.takeIf { it.isNotBlank() } ?: githubUrl(key)
                                shareUrl(ctx, key, u)
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_4758605fb3)) }, leadingIcon = { Icon(Icons.Filled.OpenInNew, null) }, onClick = {
                                showMenu = false; openExternalBrowser(ctx, repo?.html_url)
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_f9e7e35bef)) }, leadingIcon = { Icon(Icons.Filled.Download, null) }, onClick = {
                                showMenu = false
                                startZipDownload()
                            })
                            DropdownMenuItem(text = { Text(Res.t(R.string.csv_a46cb460f9)) }, onClick = {
                                showMenu = false
                                Bus.actions.launch {
                                    runCatching { Api.fork(owner, name) }
                                        .onSuccess {
                                            Cfg.touchRepo(key)
                                            repo = repo?.copy(forks_count = (repo?.forks_count ?: 0) + 1)
                                            repo?.let { UiCache.repoData[key] = it }
                                            snackbar.showSnackbar(Res.t(R.string.dyn_a22f0e499d, it.full_name)); msg = it.full_name
                                        }
                                        .onFailure { snackbar.showSnackbar(Res.t(R.string.dyn_0b1b0ce9ce, it.message)) }
                                }
                            })
                            DropdownMenuItem(text = { Text(if (Cfg.isRepoMuted(key)) Res.t(R.string.csv_34c4a72a47) else Res.t(R.string.csv_2cd16cb46b)) }, onClick = {
                                showMenu = false
                                val muted = !Cfg.isRepoMuted(key)
                                Cfg.setRepoMuted(key, muted)
                                Toast.makeText(ctx, if (muted) Res.t(R.string.dyn_fb64be31ed, key) else Res.t(R.string.dyn_1383d033e0, key), Toast.LENGTH_SHORT).show()
                            })
                            if (repo?.permissions?.push == true) {
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_178ca9aaf9)) }, leadingIcon = { Icon(Icons.Filled.Edit, null) }, onClick = {
                                    showMenu = false; nav.navigate("edit/$owner/$name")
                                })
                            }
                            if (repo?.permissions?.admin == true) {
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_fc1ba0e06e)) }, leadingIcon = { Icon(Icons.Filled.Delete, null, tint = GH.red) }, onClick = {
                                    showMenu = false; confirmDelete = true
                                })
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (loading && repo == null) { LoadingBox(); return@Column }
            error?.let { e -> ErrorBox(e) { scope.launch { load() } }; return@Column }
            val r = repo ?: return@Column

            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 14.dp, vertical = 5.dp)) {
                // 紧凑头部：作者、Star/复刻/关注/议题合成一行横向滚动，描述只占一行；
                // 语言百分比改由下面的语言条图例显示，不再单独占一行。这样切页签高度不变，
                // 下面的代码/议题/概览可滑动区域能多出约 40dp。
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(r.owner?.avatar_url, 24, Modifier.clickable { r.owner?.login?.let { nav.navigate("user/$it") } }, name = r.owner?.login)
                    Spacer(Modifier.width(7.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(r.full_name, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                                .clickable { r.owner?.login?.let { nav.navigate("user/$it") } })
                            // 私有 / 复刻 / 归档 / 已禁用 一律照列表那套显示：
                            // 之前这里只画了「私有」，归档仓库点进来就跟没归档一样。
                            RepoStateTags(r, firstGap = 5.dp)
                        }
                        val issueCount = IssueCounts.get(r.full_name) ?: r.open_issues_count
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(Res.t(R.string.dyn_1fedcb67a8, r.owner?.login ?: owner), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clickable { r.owner?.login?.let { nav.navigate("user/$it") } })
                            Text(" · Star ${r.stargazers_count}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { peopleDialog = 0 }.padding(horizontal = 2.dp))
                            Text(Res.t(R.string.dyn_dfecabdbb4, r.forks_count), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { peopleDialog = 1 }.padding(horizontal = 2.dp))
                            Text(Res.t(R.string.dyn_ac799746e1, r.subscribers_count), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { peopleDialog = 2 }.padding(horizontal = 2.dp))
                            Text(Res.t(R.string.dyn_8245ac235d, issueCount), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                r.description?.takeIf { it.isNotBlank() }?.let { desc ->
                    Spacer(Modifier.height(2.dp))
                    TranslateBlock(
                        text = desc,
                        style = androidx.compose.ui.text.TextStyle(fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant),
                        modifier = Modifier.fillMaxWidth(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        trailing = if (desc.length > 24) {
                            {
                                Text(Res.t(R.string.csv_42d39e0280), fontSize = 10.sp, color = GH.blue,
                                    maxLines = 1, softWrap = false,
                                    modifier = Modifier.clickable { showDesc = true }.padding(2.dp))
                            }
                        } else null
                    )
                }
                // 不论切到概览、代码还是议题，这一条都固定显示；各页签头部高度一致，
                // 切页签时不会因为语言条突然消失而整页往上跳。
                val langsShown = languages.ifEmpty { r.language?.let { mapOf(it to 1L) } ?: emptyMap() }
                Spacer(Modifier.height(5.dp))
                if (langsShown.isNotEmpty()) {
                    LanguageBar(langsShown, legend = true)
                } else {
                    Text(Res.t(R.string.csv_503ff8bda9), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            ScrollableTabRow(
                selectedTabIndex = tab,
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = GH.blue,
                edgePadding = 4.dp,
                divider = { Divider1() }
            ) {
                listOf(
                    R.string.tab_overview, R.string.tab_code, R.string.tab_issues, R.string.tab_pulls,
                    R.string.tab_workflows, R.string.tab_releases, R.string.tab_commits, R.string.tab_discussions,
                    R.string.tab_contributors
                ).forEachIndexed { i, resId ->
                    Tab(selected = tab == i, onClick = { tab = i }, text = { Text(stringResource(resId), fontSize = 12.sp) })
                }
            }

            ActiveDownloadStrip(repo?.full_name)

            Box(Modifier.weight(1f)) {
                key(refreshSeq) {
                when (tab) {
                    0 -> OverviewTab(nav, owner, name, r, latestReleaseAt,
                        initialScroll = UiCache.repoOverviewScroll[key] ?: 0,
                        onScroll = { UiCache.repoOverviewScroll[key] = it })
                    1 -> CodeTab(nav, owner, name, r)
                    2 -> IssueListTab(nav, owner, name)
                    3 -> PullListTab(nav, owner, name)
                    4 -> ActionsTab(nav, owner, name, r)
                    5 -> ReleasesTab(owner, name, r)
                    6 -> CommitsTab(nav, owner, name, r)
                    7 -> DiscussionsTab(nav, owner, name, r)
                    8 -> ContributorsTab(nav, owner, name)
                }
                }
            }
        }
    }

    if (confirmDelete) {
        var input by rememberSaveable { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(Res.t(R.string.csv_fc1ba0e06e)) },
            text = {
                Column {
                    Text(Res.t(R.string.dyn_5d1866b2f9, owner, name), fontSize = 13.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(input, { input = it }, label = { Text(name) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        isError = input.isNotBlank() && input != name)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { input = name }) { Text(Res.t(R.string.dyn_aecbd47721, name), fontSize = 12.sp) }
                        TextButton(onClick = {
                            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                            val txt = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
                            if (txt.isNotEmpty()) input = txt
                        }) { Text(Res.t(R.string.csv_eafbece101), fontSize = 12.sp) }
                        if (input.isNotBlank() && input != name) {
                            Text(Res.t(R.string.csv_bf2db1f5c2), fontSize = 11.sp, color = GH.red)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = input == name, onClick = {
                    scope.launch {
                        runCatching { Api.deleteRepo(owner, name) }
                            .onSuccess {
                                confirmDelete = false
                                runCatching { val wl = Cfg.watchRepos; wl.remove("$owner/$name"); Cfg.watchRepos = wl }
                                UiCache.invalidateHome()
                                UiCache.invalidateRepo("$owner/$name")
                                Bus.poke()
                                Toast.makeText(ctx, Res.t(R.string.dyn_f6d7b6047e, owner, name), Toast.LENGTH_LONG).show()
                                nav.popBackStackSafe()
                            }
                            .onFailure { snackbar.showSnackbar(Res.t(R.string.dyn_c98304dcce, it.message)) }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    if (peopleDialog >= 0) {
        PeopleDialog(nav, owner, name, peopleDialog) { peopleDialog = -1 }
    }

    if (showDesc) {
        AlertDialog(
            onDismissRequest = { showDesc = false },
            title = { Text(Res.t(R.string.csv_8e86492f87), fontSize = 14.sp) },
            text = {
                SelectionContainer {
                    Column(Modifier.heightIn(max = 440.dp).verticalScroll(rememberScrollState())) {
                        TranslateBlock(repo?.description ?: "",
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, lineHeight = 20.sp))
                    }
                }
            },
            confirmButton = { TextButton({ showDesc = false }) { Text(Res.t(R.string.csv_b15d91274e)) } },
            dismissButton = { TextButton({ copyText(ctx, repo?.description ?: "", Res.t(R.string.csv_d4ede2a8f7)) }) { Text(Res.t(R.string.csv_79d3abe929)) } }
        )
    }
}

@Composable
fun LanguageBar(languages: Map<String, Long>, legend: Boolean = true) {
    val total = languages.values.sum().coerceAtLeast(1)
    val entries = languages.entries.take(6)
    Column {
        Row(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)).background(MaterialTheme.colorScheme.surfaceVariant)) {
            entries.forEach { (k, v) ->
                Box(Modifier.weight(v.toFloat().coerceAtLeast(0.01f)).fillMaxHeight().background(GH.langColor(k)))
            }
        }
        if (legend) {
        Spacer(Modifier.height(3.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            entries.forEach { (k, v) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp)).background(GH.langColor(k)))
                    Spacer(Modifier.width(3.dp))
                    Text("$k ${String.format(java.util.Locale.US, "%.1f", v * 100.0 / total)}%", fontSize = 9.sp, maxLines = 1,
                        softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        }
    }
}

@Composable
fun OverviewTab(
    nav: NavController,
    owner: String,
    name: String,
    r: Repo,
    latestReleaseAt: String? = null,
    initialScroll: Int = 0,
    onScroll: (Int) -> Unit = {}
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val key = "$owner/$name"
    val scrollState = rememberScrollState(initialScroll)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }.collect { onScroll(it) }
    }
    var readme by remember(owner, name) { mutableStateOf(UiCache.repoReadme[key]) }
    var readmeLoading by remember(owner, name) {
        mutableStateOf(readme == null && key !in UiCache.repoReadmeLoaded)
    }
    var readmeSha by remember(owner, name) { mutableStateOf<String?>(null) }
    /** README 实际所在路径（README.md / readme.md 等）；保存时必须按原路径写回，避免新建第二个 README。 */
    var readmePath by remember(owner, name) { mutableStateOf<String?>(null) }
    var showEdit by rememberSaveable { mutableStateOf(false) }
    var editText by rememberSaveable { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var readmeTr by remember(owner, name) { mutableStateOf<String?>(null) }
    var readmeTrTarget by remember(owner, name) { mutableStateOf<String?>(null) }
    var readmeTrSource by remember(owner, name) { mutableStateOf<String?>(null) }
    var readmeShowOriginal by remember(owner, name) { mutableStateOf(false) }
    var readmeTrLoading by remember(owner, name) { mutableStateOf(false) }
    var readmeTarget by remember(owner, name) { mutableStateOf(Cfg.translateTarget) }
    var readmePicker by remember { mutableStateOf(false) }
    val readmeTranslatable = readme?.let { TranslateApi.isTranslatable(it) } ?: false
    val readmeSame = readme == null || !readmeTranslatable || TranslateApi.sameLanguage(readme ?: "", readmeTarget)
    var readmeError by remember(owner, name) { mutableStateOf<String?>(null) }
    var readmeJob by remember(owner, name) { mutableStateOf<Job?>(null) }
    var readmeSeq by remember(owner, name) { mutableStateOf(0) }

    fun cancelReadme() {
        readmeJob?.cancel()
        readmeJob = null
        readmeSeq++
        readmeTrLoading = false
        Toast.makeText(ctx, Res.t(R.string.csv_038b291633), Toast.LENGTH_SHORT).show()
    }

    fun startReadme(to: String) {
        val src = readme?.trim().orEmpty()
        if (src.isBlank()) return
        if (!TranslateApi.isTranslatable(src)) {
            readmeTrLoading = false
            readmeError = Res.t(R.string.csv_46f59cdcb5)
            Toast.makeText(ctx, readmeError, Toast.LENGTH_SHORT).show()
            return
        }
        if (TranslateApi.sameLanguage(src, to)) {
            readmeTrLoading = false
            readmeError = Res.t(R.string.dyn_d665280c61, TranslateApi.label(to))
            Toast.makeText(ctx, readmeError, Toast.LENGTH_SHORT).show()
            return
        }
        readmeJob?.cancel()
        val seq = ++readmeSeq
        val cacheKey = "$owner/$name|${src.length}|${src.hashCode()}|$to"
        // 同一个仓库、同一份 README、同一个目标语言，第二次直接秒出，不再重新等接口。
        Cfg.readmeTranslation(cacheKey)?.let { cached ->
            readmeTrLoading = false
            readmeError = null
            readmeTr = cached
            readmeTrTarget = to
            readmeTrSource = src
            readmeShowOriginal = false
            Toast.makeText(ctx, Res.t(R.string.csv_fabab54bdf), Toast.LENGTH_SHORT).show()
            return
        }
        readmeTrLoading = true
        readmeError = null
        readmeTr = null
        readmeTrTarget = null
        readmeTrSource = null
        readmeJob = scope.launch {
            try {
                val translated = withTimeout(300_000L) {
                    TranslateApi.translate(src.take(100_000), to) { partial ->
                        // 第一段/后续段一完成就先显示，长 README 不用整篇等完才出字。
                        scope.launch {
                            if (seq == readmeSeq && partial.isNotBlank()) {
                                readmeTr = partial
                                readmeTrTarget = to
                                readmeTrSource = src
                                readmeShowOriginal = false
                            }
                        }
                    }.text
                }
                if (seq == readmeSeq) {
                    readmeTr = translated
                    readmeTrTarget = to
                    readmeTrSource = src
                    readmeShowOriginal = false
                    Cfg.saveReadmeTranslation(cacheKey, translated)
                }
            } catch (e: TimeoutCancellationException) {
                if (seq == readmeSeq) {
                    readmeTr = null
                    readmeError = Res.t(R.string.csv_cb227bd937)
                    Toast.makeText(ctx, readmeError, Toast.LENGTH_LONG).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (seq == readmeSeq) {
                    readmeTr = null
                    readmeError = e.message ?: Res.t(R.string.csv_032ee1e346)
                    Toast.makeText(ctx, Res.t(R.string.dyn_5dd7f7b052, readmeError), Toast.LENGTH_LONG).show()
                }
            } finally {
                if (seq == readmeSeq) readmeTrLoading = false
            }
        }
    }

    LaunchedEffect(owner, name) {
        // 先用缓存秒开，再静默核对最新 README；不先清空，滚动位置不会被拉回顶部。
        val cached = UiCache.repoReadme[key]
        if (cached != null) {
            readme = cached
            readmeLoading = false
        } else {
            readmeLoading = readme == null
        }
        var loadedPath: String? = null
        var loadedContent: String? = null
        val readmeCandidates = listOf("README.md", "readme.md", "README.rst", "README.markdown", "README.txt", "README")
        for (cand in readmeCandidates) {
            if (loadedContent != null) break
            runCatching { Api.fileContent(owner, name, cand, r.default_branch) }
                .onSuccess { loadedContent = it; loadedPath = cand }
        }
        val content = loadedContent
        if (content != null) {
            readme = content
            readmePath = loadedPath
            UiCache.repoReadme[key] = content
            UiCache.repoReadmeLoaded.add(key)
        }
        // 编辑时再按需取 sha，不在每次切页签时多打一个文件接口。
        readmeLoading = false
    }

    LaunchedEffect(readme, readmeTarget) {
        if (Cfg.translateAuto && !readme.isNullOrBlank() && readmeTranslatable &&
            (readmeTr == null || readmeTrSource != readme!!.trim()) &&
            !TranslateApi.sameLanguage(readme!!, readmeTarget)) {
            startReadme(readmeTarget)
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(14.dp)) {
        // 语言条已经固定在仓库头部，所有页签都能看到，这里不再重复一条
        KeyValue(Res.t(R.string.csv_bfc04cfda7), r.default_branch ?: "main", onClick = { })
        KeyValue(Res.t(R.string.csv_295bb704f5), r.language ?: "—")
        KeyValue(Res.t(R.string.csv_e883fb0b02), r.license?.name ?: Res.t(R.string.csv_043bf21e4f))
        KeyValue(Res.t(R.string.csv_d9ac9228e8), fullTime(r.created_at))
        // 分开显示：updated_at 只是仓库资料（描述/设置/Star 等）变化，pushed_at 才是真的有代码推送
        KeyValue(Res.t(R.string.csv_0f5849c44b), timeAgo(r.updated_at))
        KeyValue(Res.t(R.string.csv_c989d2dc24), timeAgo(r.pushed_at))
        latestReleaseAt?.let { KeyValue(Res.t(R.string.csv_33318a4afa), timeAgo(it)) }
        KeyValue(Res.t(R.string.csv_972d5f82f3), humanSize(r.size * 1024))
        KeyValue(Res.t(R.string.csv_b04ec75cde), r.homepage, onClick = { openUrl(ctx, r.homepage) })
        r.topics?.takeIf { it.isNotEmpty() }?.let { ts ->
            Spacer(Modifier.height(6.dp))
            // 标签横向排列，仓库标签多时必须能左右滑，不能只显示前 6 个
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ts.forEach { t -> TinyTag(t, GH.blue) }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                nav.navigate("user/${r.owner?.login}")
            }) { Text(Res.t(R.string.csv_1a8f1f1b9d), fontSize = 12.sp) }
            OutlinedButton(onClick = {
                val branch = r.default_branch ?: "main"
                val fname = "${r.name}-$branch.zip"
                Toast.makeText(ctx, Res.t(R.string.csv_835ace8a4d), Toast.LENGTH_SHORT).show()
                Downloader.startDownload(ctx, "https://github.com/${r.full_name}/archive/refs/heads/$branch.zip", fname, token = Cfg.token,
                    source = Res.t(R.string.csv_47415cb736), repo = r.full_name,
                    onDone = { },
                    onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
            }) { Text(Res.t(R.string.csv_ea0009993a), fontSize = 12.sp) }
            OutlinedButton(onClick = { openExternalBrowser(ctx, r.html_url) }) { Text(Res.t(R.string.csv_912302cb02), fontSize = 12.sp) }
        }
        Spacer(Modifier.height(12.dp))
        Divider1()
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("README", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, softWrap = false, modifier = Modifier.weight(1f))
            if (!readme.isNullOrBlank()) {
                val sameLang = readmeSame
                val hasTr = readmeTr != null && readmeTrTarget == readmeTarget && readmeTrSource == readme!!.trim()
                val action = when {
                    !readmeTranslatable -> Res.t(R.string.csv_46f59cdcb5)
                    sameLang -> Res.t(R.string.dyn_67d73fb8f5, TranslateApi.label(readmeTarget))
                    readmeTrLoading -> Res.t(R.string.csv_f3255c435b)
                    hasTr && readmeShowOriginal -> Res.t(R.string.csv_284fd46cb5)
                    hasTr -> Res.t(R.string.csv_7fa213f043)
                    readmeError != null -> Res.t(R.string.csv_132c5cdcce)
                    else -> Res.t(R.string.csv_8b3607d0f4)
                }
                Text(action, fontSize = 10.sp,
                    color = when { !readmeTranslatable || sameLang -> MaterialTheme.colorScheme.onSurfaceVariant; readmeTrLoading -> GH.red; else -> GH.blue },
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.clickable(enabled = readmeTranslatable && !sameLang) {
                        when {
                            readmeTrLoading -> cancelReadme()
                            hasTr -> readmeShowOriginal = !readmeShowOriginal
                            else -> startReadme(readmeTarget)
                        }
                    }.padding(horizontal = 6.dp, vertical = 2.dp))
                Text(Res.t(R.string.dyn_30540d3aac, TranslateApi.label(readmeTarget)), fontSize = 9.sp, color = GH.blue,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.clickable { readmePicker = true }.padding(horizontal = 6.dp, vertical = 2.dp))
            }
            Text(Res.t(R.string.csv_95b351c862), fontSize = 11.sp, color = GH.blue, maxLines = 1, softWrap = false,
                modifier = Modifier.clickable {
                    editText = readme ?: ""
                    showEdit = true
                }.padding(horizontal = 6.dp, vertical = 2.dp))
        }
        if (readmePicker) {
            LanguagePickerDialog(selected = readmeTarget, onPick = { code ->
                readmePicker = false
                readmeJob?.cancel()
                readmeSeq++
                readmeTrLoading = false
                readmeTarget = code
                readmeTr = null
                readmeTrTarget = null
                readmeTrSource = null
                readmeShowOriginal = false
                readmeError = null
                if (!Cfg.translateAuto) startReadme(code)
            }, onDismiss = { readmePicker = false })
        }
        if (readmeTrLoading && (readme?.length ?: 0) > 3_000) {
            Text(Res.t(R.string.csv_f7869367f8), fontSize = 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (readmeError != null && !TranslateApi.sameLanguage(readme.orEmpty(), readmeTarget)) {
            Text(Res.t(R.string.dyn_8ab14b7df3, readmeError), fontSize = 9.sp, color = GH.red,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        when {
            readmeLoading -> LoadingBox()
            readme.isNullOrBlank() -> EmptyBox(Res.t(R.string.csv_5ed8b3d0a3))
            else -> MdText(
                if (readmeShowOriginal || readmeSame || readmeTr == null || readmeTrTarget != readmeTarget || readmeTrSource != readme!!.trim())
                    readme!!.take(100_000)
                else readmeTr!!.take(100_000),
                baseSize = 13,
                imageBase = "https://raw.githubusercontent.com/$owner/$name/${r.default_branch ?: "main"}/",
                linkBase = "https://github.com/$owner/$name/blob/${r.default_branch ?: "main"}/"
            )
        }
        Spacer(Modifier.height(30.dp))
    }

    if (showEdit) {
        AlertDialog(
            onDismissRequest = { if (!saving) showEdit = false },
            title = { Text(if (readme.isNullOrBlank()) Res.t(R.string.csv_9821c9676d) else Res.t(R.string.csv_db75bc2548), fontSize = 15.sp) },
            text = {
                Column {
                    OutlinedTextField(editText, { editText = it }, modifier = Modifier.fillMaxWidth().heightIn(min = 180.dp, max = 360.dp),
                        label = { Text(Res.t(R.string.csv_379cda60d8)) }, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp, fontFamily = FontFamily.Monospace))
                    Spacer(Modifier.height(6.dp))
                    Text(Res.t(R.string.repo_commit_branch, r.default_branch ?: "main"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(enabled = !saving, onClick = {
                    saving = true
                    kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                        try {
                            val branch = r.default_branch ?: "main"
                            val path = readmePath ?: runCatching { Api.fileItem(owner, name, "README.md", branch).path }.getOrNull() ?: "README.md"
                            val sha = readmeSha ?: runCatching { Api.fileItem(owner, name, path, branch).sha }.getOrNull()
                            Api.putFile(owner, name, path, if (readme.isNullOrBlank()) "Create README.md" else "Update README.md",
                                android.util.Base64.encodeToString(editText.toByteArray(), android.util.Base64.NO_WRAP), sha, branch)
                            readme = editText
                            readmeSha = null
                            UiCache.repoReadme[key] = editText
                            UiCache.repoReadmeLoaded.add(key)
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                Toast.makeText(ctx, Res.t(R.string.csv_64bceb848a), Toast.LENGTH_SHORT).show()
                                showEdit = false
                            }
                        } catch (e: Exception) {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                                Toast.makeText(ctx, Res.t(R.string.dyn_a1820dd95c, e.message), Toast.LENGTH_LONG).show()
                            }
                        } finally {
                            saving = false
                        }
                    }
                }) { Text(if (saving) Res.t(R.string.csv_9b5d32d18c) else Res.t(R.string.csv_be5fbbe34c)) }
            },
            dismissButton = { TextButton({ showEdit = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}


@Composable
fun CommitsTab(nav: NavController, owner: String, name: String, repo: Repo) {
    val scope = rememberCoroutineScope()
    var branch by remember { mutableStateOf(repo.default_branch ?: "main") }
    fun ck() = "$owner/$name|$branch"
    var list by remember { mutableStateOf(UiCache.repoCommits[ck()] ?: emptyList()) }
    var loading by remember { mutableStateOf(list.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var branches by remember { mutableStateOf(listOf(repo.default_branch ?: "main")) }
    var menu by remember { mutableStateOf(false) }

    suspend fun load(p: Int, replace: Boolean, silent: Boolean = false) {
        if (p == 1 && !silent) loading = true
        try {
            val pg = Api.commits(owner, name, branch, p)
            list = if (replace) pg.items else list + pg.items
            if (replace) UiCache.repoCommits[ck()] = list
            hasNext = pg.hasNext; page = p; error = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
        loading = false
    }
    LaunchedEffect(branch) {
        val cached = UiCache.repoCommits[ck()]
        if (cached != null && cached.isNotEmpty()) { list = cached; loading = false; load(1, true, silent = true) } else load(1, true)
    }
    LaunchedEffect(branch) {
        while (isActive) {
            delay(2_000L)
            if (page == 1 && !loading) runCatching { load(1, true, silent = true) }
        }
    }
    LaunchedEffect(Unit) {
        runCatching { Api.branches(owner, name).map { it.name } }.onSuccess { if (it.isNotEmpty()) branches = it }
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                TextButton(onClick = { menu = true }) {
                    Text(branch, fontSize = 12.sp); Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp))
                }
                DropdownMenu(menu, { menu = false }) {
                    branches.forEach { b -> DropdownMenuItem(text = { Text(b, fontSize = 12.sp) }, onClick = { branch = b; menu = false }) }
                }
            }
            Spacer(Modifier.weight(1f))
            Text(Res.t(R.string.dyn_5de5c16886, list.size), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            loading && list.isEmpty() -> LoadingBox()
            error != null -> ErrorBox(error) { scope.launch { load(1, true) } }
            list.isEmpty() -> EmptyBox(Res.t(R.string.csv_3ba63d4da6))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.sha }) { c ->
                    Row(Modifier.fillMaxWidth().clickable {
                        nav.navigate("commit/$owner/$name/${c.sha}")
                    }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(c.author?.avatar_url ?: c.committer?.avatar_url, 26)
                        Spacer(Modifier.width(9.dp))
                        Column(Modifier.weight(1f)) {
                            Text(c.commit?.message?.lineSequence()?.firstOrNull() ?: Res.t(R.string.csv_951a339c52),
                                fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text("${c.author?.login ?: c.commit?.author?.name ?: ""} · ${timeAgo(c.commit?.author?.date)} · ${c.sha.take(7)}",
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Divider1()
                }
                if (hasNext) item {
                    TextButton(onClick = { scope.launch { load(page + 1, false) } }, modifier = Modifier.fillMaxWidth()) { Text(Res.t(R.string.csv_7728154995), fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
fun ContributorsTab(nav: NavController, owner: String, name: String) {
    val ck = "$owner/$name"
    var list by remember { mutableStateOf(UiCache.repoContributors[ck] ?: emptyList()) }
    var loading by remember { mutableStateOf(list.isEmpty()) }
    LaunchedEffect(owner, name) {
        // 贡献者是真实数据，页面开着就持续补最新；有缓存先显示，不闪 loading。
        while (isActive) {
            runCatching { Api.contributors(owner, name) }.onSuccess {
                list = it
                UiCache.repoContributors[ck] = it
            }
            loading = false
            delay(3_000L)
        }
    }
    if (loading) { LoadingBox(); return }
    if (list.isEmpty()) { EmptyBox(Res.t(R.string.csv_31760bfcc5)); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.id }) { u ->
            Row(Modifier.fillMaxWidth().clickable { nav.navigate("user/${u.login}") }.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(u.avatar_url, 34)
                Spacer(Modifier.width(10.dp))
                Text(u.login, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(Res.t(R.string.dyn_c89a315da2, u.contributions), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Divider1()
        }
    }
}

@Composable
fun PeopleDialog(nav: NavController, owner: String, name: String, kind: Int, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var list by remember { mutableStateOf<List<Any>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var page by remember { mutableStateOf(1) }
    var hasMore by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }

    suspend fun fetch(p: Int) {
        if (kind == 3) {
            if (p > 1) return
            val items = runCatching { Api.contributors(owner, name) }.getOrDefault(emptyList())
            list = items
            hasMore = false
        } else {
            var fetched: List<Any>
            var more: Boolean
            when (kind) {
                0 -> {
                    val pg = try { Api.stargazers(owner, name, p) }
                    catch (e: Exception) { if (p == 1) Api.stargazersGraphql(owner, name) else Page(emptyList(), false) }
                    fetched = pg.items; more = pg.hasNext
                }
                1 -> { val pg = Api.forks(owner, name, p); fetched = pg.items; more = pg.hasNext }
                else -> { val pg = Api.watchers(owner, name, p); fetched = pg.items; more = pg.hasNext }
            }
            list = if (p == 1) fetched else list + fetched
            hasMore = more
        }
        page = p
    }

    LaunchedEffect(kind) {
        loading = true
        err = null
        try { fetch(1) } catch (e: Exception) { err = e.message }
        loading = false
    }

    val title = when (kind) { 0 -> Res.t(R.string.csv_d60825c7a7); 1 -> Res.t(R.string.csv_23a5bcc71d); 2 -> Res.t(R.string.csv_a99c715907); else -> Res.t(R.string.csv_5584b3522a) }
    val emptyText = when (kind) {
        0 -> Res.t(R.string.csv_9424720512)
        1 -> Res.t(R.string.csv_208527b9e4)
        2 -> Res.t(R.string.csv_08e930ff4a)
        else -> Res.t(R.string.csv_31760bfcc5)
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(title, fontSize = 15.sp) },
        text = {
            Box(Modifier.fillMaxWidth().heightIn(max = 430.dp)) {
                when {
                    loading -> LoadingBox()
                    err != null -> EmptyBox(when {
                        kind == 2 -> Res.t(R.string.csv_5a0abcc25b)
                        kind == 0 -> Res.t(R.string.csv_7e72f235a8)
                        else -> Res.t(R.string.dyn_0a3d124c8f, err)
                    })
                    list.isEmpty() -> EmptyBox(emptyText)
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Text(Res.t(R.string.dyn_d71994e064, list.size) + if (hasMore) Res.t(R.string.csv_b4a8397e15) else Res.t(R.string.csv_9c60d55f49),
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 4.dp))
                        }
                        // 用 LazyColumn 而不是 Column：只给可视区域的头像发请求，
                        // 不会一次并发几十张图，后面的用户不会全部退化成字母头像。
                        items(list) { item ->
                            val (login, avatar, extra) = when (item) {
                                is User -> Triple(item.login, item.avatar_url,
                                    if (kind == 3) Res.t(R.string.dyn_ba18a80f9f, item.contributions) else if (kind == 2) Res.t(R.string.csv_17ecd48979) else Res.t(R.string.csv_9c562b9086))
                                is Repo -> Triple(item.full_name, item.owner?.avatar_url, "${item.stargazers_count} star")
                                else -> Triple("", null, "")
                            }
                            Row(Modifier.fillMaxWidth().clickable {
                                onClose(); if (!login.contains("/")) nav.navigate("user/$login")
                                else nav.navigate("repo/${login.split("/")[0]}/${login.split("/")[1]}")
                            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(avatar, 28, name = login.substringBefore("/"))
                                Spacer(Modifier.width(8.dp))
                                Text(login, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(extra, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Divider1()
                        }
                        if (hasMore) {
                            item {
                                TextButton(enabled = !loadingMore, onClick = {
                                    scope.launch {
                                        loadingMore = true
                                        runCatching { fetch(page + 1) }.onFailure { err = it.message }
                                        loadingMore = false
                                    }
                                }, modifier = Modifier.fillMaxWidth()) {
                                    Text(if (loadingMore) Res.t(R.string.csv_fb4ca1cf1b) else Res.t(R.string.csv_7728154995), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(Res.t(R.string.csv_b15d91274e)) } }
    )
}


@Composable
fun ActiveDownloadStrip(repoFilter: String? = null) {
    val ctx = LocalContext.current
    val map by Downloader.state.collectAsState()
    val active = map.values.filter {
        it.active &&
            (repoFilter == null || Downloader.repoOf(it.fileName) == repoFilter)
    }
    // 完成后还留一张最近的卡片，带“打开”：APK 直接安装，图片/视频就地预览
    val done = map.values.filter {
        it.status == "已完成" && (repoFilter == null || Downloader.repoOf(it.fileName) == repoFilter) &&
            it.localPath?.let { p -> java.io.File(p).exists() } == true
    }.sortedByDescending { it.completedAt }.take(1)
    val shown = active + done
    if (shown.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        shown.take(3).forEach { d ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(d.fileName, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (d.status == "已完成") {
                    TextButton(onClick = { d.localPath?.let { PreviewBus.open(ctx, java.io.File(it)) } },
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(Res.t(R.string.csv_d7098f5050), fontSize = 11.sp, color = GH.blue)
                    }
                    IconButton({ Downloader.clearState(d.fileName) }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Filled.Close, Res.t(R.string.csv_def9e98b60), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    Text(if (d.total > 0) "${d.percent}%" else d.status, fontSize = 11.sp, color = GH.blue)
                    IconButton({ Downloader.cancelDownload(d.fileName) }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Filled.Close, Res.t(R.string.csv_84fac4675b), Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            val doneStatus = d.status == "已完成" || d.status == "已下载"
            if (!doneStatus) {
                LinearProgressIndicator(
                    progress = { if (d.total > 0) d.percent / 100f else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 3.dp)
                )
                Text(downloadAmountText(d), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (d.total <= 0) Text(d.status, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text(Res.t(R.string.repo_download_done, humanSize(d.total), d.publicPath ?: ""), fontSize = 10.sp, color = GH.green)
            }
        }
    }
}
