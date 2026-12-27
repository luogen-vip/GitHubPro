package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Artifact
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Job
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.Run
import com.luogen.ghpro.data.Step
import com.luogen.ghpro.data.Workflow
import com.luogen.ghpro.download.Downloader
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** GitHub Actions 里仍会变化的状态；这些状态需要每秒计时、快速轮询。 */
private fun isLiveStatus(status: String?): Boolean =
    status == "in_progress" || status == "queued" || status == "pending" || status == "waiting"

@Composable
fun ActionsTab(nav: NavController, owner: String, name: String, repo: Repo) {
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val cacheKey = "$owner/$name"
    var workflows by remember { mutableStateOf<List<Workflow>>(emptyList()) }
    var runs by remember { mutableStateOf(UiCache.repoRuns[cacheKey] ?: emptyList()) }
    var loading by remember { mutableStateOf(runs.isEmpty()) }
    // 分页：以前只拉第 1 页 20 条并且每秒刷新会把它冲回 20 条，
    // 用户滑到底就再也看不到更早的工作流。现在按页累积，滑到底自动续拉。
    var page by remember { mutableStateOf(maxOf(1, (UiCache.repoRuns[cacheKey]?.size ?: 0) / 20)) }
    var hasNext by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var lastSync by remember { mutableStateOf(0L) }
    var autoOn by remember { mutableStateOf(Cfg.autoRefresh) }
    var showWf by remember { mutableStateOf(false) }
    // 通知/监听服务一发现新工作流或状态变化，列表立刻拉一次，不用等下一次轮询。
    val busTick by Bus.tick.collectAsState()

    suspend fun load(silent: Boolean = false) {
        if (!silent) loading = true
        try {
            val (fresh, more) = Api.runs(owner, name, 1)
            // 刷新只覆盖第一页，已经加载出来的旧页原样保留，避免一秒一次刷新把列表砍回 20 条。
            runs = if (runs.size <= fresh.size) fresh
                   else {
                       val ids = fresh.map { it.id }.toHashSet()
                       fresh + runs.filter { it.id !in ids }
                   }
            if (runs.size <= fresh.size) { page = 1; hasNext = more } 
            UiCache.repoRuns[cacheKey] = runs
            if (workflows.isEmpty()) workflows = runCatching { Api.workflows(owner, name) }.getOrDefault(emptyList())
            error = null
            lastSync = System.currentTimeMillis()
        } catch (e: Exception) { if (!silent) error = e.message }
        loading = false
    }

    // 续拉下一页；用 id 去重，避免和刷新回来的第一页重复。
    suspend fun loadMore() {
        if (loadingMore || !hasNext) return
        loadingMore = true
        try {
            val (items, more) = Api.runs(owner, name, page + 1)
            if (items.isEmpty()) hasNext = false
            else {
                val known = runs.map { it.id }.toHashSet()
                val add = items.filter { it.id !in known }
                runs = runs + add
                page = page + 1
                hasNext = more
                UiCache.repoRuns[cacheKey] = runs
            }
        } catch (_: Exception) {
        } finally { loadingMore = false }
    }

    // 有缓存也立刻拉一次：从详情返回或重新进入列表时，不能先拿旧状态顶着。
    LaunchedEffect(owner, name) { load(silent = runs.isNotEmpty()) }
    // 就算关掉了“自动刷新”，只要列表里还有正在跑的任务，也低频对一次服务端：
    // 否则任务早已成功、列表还拿着 in_progress 快照，耗时会一直往上加，永远停不下来。
    LaunchedEffect(autoOn, runs.any { isLiveStatus(it.status) }) {
        if (autoOn) return@LaunchedEffect
        while (isActive && runs.any { isLiveStatus(it.status) }) {
            delay(3_000L)
            load(true)
        }
    }
    LaunchedEffect(autoOn) {
        while (isActive && autoOn) {
            // 工作流列表 1 秒刷新：新运行、开始、成功、失败都尽快出现。
            delay(1_000L)
            load(true)
        }
    }
    LaunchedEffect(busTick) {
        if (busTick > 0L) load(true)
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton({ scope.launch { load() } }) { Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)) }
            Text(if (lastSync == 0L) Res.t(R.string.csv_2b76972cd5) else Res.t(R.string.dyn_644ae2fff7, (System.currentTimeMillis() - lastSync) / 1000),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            Text(Res.t(R.string.csv_3aed2c11e9), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Switch(checked = autoOn, onCheckedChange = { autoOn = it }, modifier = Modifier.height(28.dp))
            IconButton({ showWf = !showWf }) { Text(Res.t(R.string.csv_228526dc65), fontSize = 10.sp, color = GH.blue) }
        }

        if (showWf && workflows.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
                .background(MaterialTheme.colorScheme.surface).padding(10.dp)) {
                workflows.forEach { w ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(w.name, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TinyTag(w.state, if (w.state == "active") GH.green else MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(6.dp))
                        Text(Res.t(R.string.csv_4c763bb67e), fontSize = 10.sp, color = GH.blue,
                            modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable {
                                scope.launch {
                                    try { Api.dispatch(owner, name, w.id, repo.default_branch ?: "main"); Cfg.touchRepo("$owner/$name"); load() }
                                    catch (e: Exception) {
                                        Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, e.message), Toast.LENGTH_LONG).show()
                                    }
                                }
                            }.padding(horizontal = 6.dp, vertical = 4.dp))
                    }
                }
            }
        }

        when {
            loading && runs.isEmpty() -> LoadingBox()
            error != null -> ErrorBox(error) { scope.launch { load() } }
            runs.isEmpty() -> EmptyBox(Res.t(R.string.csv_8a46f14afd))
            else -> {
                val listState = rememberLazyListState()
                // 滑到倒数第 3 条就预取下一页：手感到“一直能往下滑”，不是滑到底点按钮。
                LaunchedEffect(listState, runs.size, hasNext) {
                    snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                        .collect { last ->
                            if (hasNext && !loadingMore && last >= runs.size - 3) loadMore()
                        }
                }
                LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(runs, key = { "${it.id}-${it.run_number}" }) { run ->
                        RunRow(run) { nav.navigate("run/$owner/$name/${run.id}") }
                        Divider1()
                    }
                    if (hasNext) item {
                        TextButton(onClick = { scope.launch { loadMore() } }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (loadingMore) Res.t(R.string.csv_7728154995) else Res.t(R.string.csv_7728154995), fontSize = 12.sp)
                        }
                    } else if (runs.isNotEmpty()) item {
                        Text(Res.t(R.string.home_end_count, runs.size), fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.fillMaxWidth().padding(14.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
fun RunRow(run: Run, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(GH.statusColor(run.status, run.conclusion)))
            Spacer(Modifier.width(7.dp))
            Text(run.display_title ?: run.name ?: Res.t(R.string.dyn_92f60133ac, run.run_number),
                fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f))
            Text("#${run.run_number}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StateChip(null, run.status, run.conclusion)
            Spacer(Modifier.width(8.dp))
            // 分支名可能很长（refs/pull/1710/head）：让它占剩余宽度并省略，
            // 否则右侧“耗时”会被挤成一行一个字，把整张卡片撑出几行空白。
            Text("${run.event ?: ""} · ${run.head_branch ?: ""}", fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, softWrap = false,
                modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            // 耗时统一只认 run_started_at：排队阶段这个时间还没生成，显示“排队中”。
            // 以前用 created_at 顶着算，列表（早一步拿到 created_at）会比详情多算排队的十几秒。
            val runLive = isLiveStatus(run.status)
            val startedAt = run.run_started_at
            if (runLive && startedAt == null) {
                Text(Res.t(R.string.run_queued_duration), fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
            } else {
                LiveDurationText(
                    startIso = startedAt ?: run.created_at,
                    endIso = run.updated_at,
                    active = runLive,
                    fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    prefix = if (runLive) Res.t(R.string.csv_1d79b3a758) else Res.t(R.string.csv_3495b58d2e)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            run.actor?.let {
                Avatar(it.avatar_url, 12); Spacer(Modifier.width(3.dp))
                Text(it.login, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.weight(1f))
            Text(Res.t(R.string.dyn_8b8274889e, timeAgo(run.created_at), run.run_attempt ?: 1), fontSize = 9.sp,
                maxLines = 1, softWrap = false, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RunDetailScreen(nav: NavController, owner: String, name: String, runId: Long) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var run by remember { mutableStateOf<Run?>(UiCache.runData[runId]) }
    var jobs by remember { mutableStateOf(UiCache.runJobs[runId] ?: emptyList()) }
    var artifacts by remember { mutableStateOf(UiCache.runArtifacts[runId] ?: emptyList()) }
    val dlStates by Downloader.state.collectAsState()
    var loading by remember { mutableStateOf(run == null) }
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var auto by remember { mutableStateOf(true) }
    var expanded by remember { mutableStateOf<Long?>(null) }
    var stepSel by remember { mutableStateOf<Pair<Job, Step>?>(null) }
    var stepLog by remember { mutableStateOf("") }
    var stepLogLoading by remember { mutableStateOf(false) }
    var stepLogError by remember { mutableStateOf<String?>(null) }
    // 删除是不可恢复操作，必须先确认：删除运行记录 / 删除构建产物
    var confirmDelRun by remember { mutableStateOf(false) }
    var confirmDelArtifact by remember { mutableStateOf<Artifact?>(null) }
    val snackbar = remember { SnackbarHostState() }

    suspend fun load(showToast: Boolean = false, includeArtifacts: Boolean = true) {
        if (showToast) refreshing = true
        try {
            // 三个请求并行发出，进入详情/刷新时不用一个等一个。
            val fresh = coroutineScope {
                val r = async { Api.run(owner, name, runId) }
                val j = async { Api.runJobs(owner, name, runId) }
                val a = if (includeArtifacts) async { Api.runArtifacts(owner, name, runId) } else null
                Triple(r.await(), j.await(), a?.await())
            }
            val freshRun = fresh.first
            if (freshRun == null) throw java.io.IOException(Res.t(R.string.csv_228526dc65))
            run = freshRun
            jobs = fresh.second
            fresh.third?.let { artifacts = it }
            UiCache.runData[runId] = freshRun
            UiCache.runJobs[runId] = jobs
            if (includeArtifacts) UiCache.runArtifacts[runId] = artifacts
            error = null
            if (showToast) Toast.makeText(ctx, Res.t(R.string.csv_a108864a93), Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            error = e.message
            if (showToast) Toast.makeText(ctx, Res.t(R.string.dyn_3a45878802, e.message), Toast.LENGTH_LONG).show()
        } finally {
            loading = false
            if (showToast) refreshing = false
        }
    }
    LaunchedEffect(runId) { load() }
    // 后台监听/通知一发现这个运行有变化，详情页也立刻刷新，不等 3 秒轮询。
    val busTick by Bus.tick.collectAsState()
    LaunchedEffect(busTick) {
        if (busTick > 0L) load(includeArtifacts = false)
    }
    LaunchedEffect(auto, run?.status) {
        while (isActive && auto) {
            val st = run?.status
            if (st != "in_progress" && st != "queued" && st != "pending") break
            // 运行详情必须实时：进行中每 2 秒拉一次；不重复拉产物，避免浪费 API 额度。
            delay(2_000L)
            load(includeArtifacts = false)
        }
        // 刚结束时补一次产物列表；产物只在运行结束后才稳定。
        if (auto && run?.status == "completed") {
            runCatching { Api.runArtifacts(owner, name, runId) }.onSuccess {
                artifacts = it
                UiCache.runArtifacts[runId] = it
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(Res.t(R.string.dyn_9a86b27d7e, run?.run_number ?: runId), fontSize = 15.sp) },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    IconButton(enabled = !refreshing, onClick = { scope.launch { load(showToast = true) } }) {
                        if (refreshing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.Refresh, Res.t(R.string.csv_694fc5efa9))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            when {
                loading && run == null -> LoadingBox()
                error != null -> ErrorBox(error) { scope.launch { load() } }
                run != null -> {
                    val r = run!!
                    var more by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                            .heightIn(max = 60.dp).padding(start = 12.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.display_title ?: r.name ?: Res.t(R.string.csv_228526dc65), fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                StateChip(null, r.status, r.conclusion)
                                Spacer(Modifier.width(6.dp))
                                Text("$owner/$name · ${r.event ?: ""} · ${r.head_branch ?: "-"} · #${r.run_number ?: runId}", fontSize = 10.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = GH.blue,
                                    modifier = Modifier.clickable { nav.navigate("repo/$owner/$name") })
                            }
                        }
                        Box {
                            IconButton({ more = true }) { Icon(Icons.Filled.MoreVert, Res.t(R.string.csv_fff96edebc)) }
                            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_b1fcee5378), fontSize = 13.sp) }, onClick = {
                                    more = false
                                    scope.launch {
                                        try { Api.rerun(owner, name, runId); Cfg.touchRepo("$owner/$name"); snackbar.showSnackbar(Res.t(R.string.csv_2528424bc8)); delay(1500); load() }
                                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                                    }
                                })
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_db1096dce8), fontSize = 13.sp) }, onClick = {
                                    more = false
                                    scope.launch {
                                        try { Api.cancelRun(owner, name, runId); snackbar.showSnackbar(Res.t(R.string.csv_2111ccbb19)); delay(1500); load() }
                                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                                    }
                                })
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_02fd9d5615), fontSize = 13.sp) }, onClick = {
                                    more = false
                                    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                    cm?.setPrimaryClip(android.content.ClipData.newPlainText(Res.t(R.string.csv_bfe68d5844), r.html_url ?: ""))
                                    Toast.makeText(ctx, Res.t(R.string.csv_2eac575ee8), Toast.LENGTH_SHORT).show()
                                })
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_74fe1d81eb), fontSize = 13.sp) }, onClick = {
                                    more = false
                                    Toast.makeText(ctx, Res.t(R.string.csv_4b4181067f), Toast.LENGTH_SHORT).show()
                                    Downloader.startDownload(ctx,
                                        "https://api.github.com/repos/$owner/$name/actions/runs/$runId/logs",
                                        "logs-$runId.zip", Cfg.token, useMirror = false,
                                        source = Res.t(R.string.csv_b68a831e2d), repo = "$owner/$name",
                                        onDone = { },
                                        onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                                })
                                DropdownMenuItem(text = { Text(Res.t(R.string.csv_c9b2b78830), fontSize = 13.sp, color = GH.red) }, onClick = {
                                    more = false
                                    confirmDelRun = true
                                })
                            }
                        }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        item {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                                KeyValue(Res.t(R.string.csv_d4285acb6d), r.actor?.login ?: r.triggering_actor?.login)
                                KeyValue(Res.t(R.string.csv_592c595891), fullTime(r.run_started_at ?: r.created_at))
                                val runLive = isLiveStatus(r.status)
                                val startedAt = r.run_started_at
                                if (runLive && startedAt == null) {
                                    KeyValue(Res.t(R.string.csv_39f1374d36), Res.t(R.string.run_queued_duration))
                                } else {
                                    KeyValueLiveDuration(
                                        label = Res.t(R.string.csv_39f1374d36),
                                        startIso = startedAt ?: r.created_at,
                                        endIso = r.updated_at,
                                        active = runLive,
                                        prefix = if (runLive) Res.t(R.string.csv_1d79b3a758) else Res.t(R.string.csv_c6a9271c51)
                                    )
                                }
                                KeyValue(Res.t(R.string.csv_939d5345ad), r.head_sha?.take(7))
                                KeyValue(Res.t(R.string.csv_93f959ef1b), r.head_commit?.message?.lineSequence()?.firstOrNull())
                            }
                            Divider1()
                        }
                        if (artifacts.isNotEmpty()) {
                            item {
                                Text(Res.t(R.string.dyn_3c44eed13c, artifacts.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(14.dp, 8.dp))
                            }
                            items(artifacts, key = { "${it.id}-${it.name}" }) { a ->
                                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(a.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${humanSize(a.size_in_bytes)} · ${timeAgo(a.created_at)} · ${if (a.expired) Res.t(R.string.artifact_expired) else Res.t(R.string.artifact_valid)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        val ast = dlStates[Downloader.sanitize("${a.name}.zip")]
                                        if (ast != null && ast.active) {
                                            Text("${downloadStatusText(ast.status)} · ${ast.percent}% · ${humanSize(ast.speed)}/s",
                                                fontSize = 10.sp, color = GH.blue)
                                            Text(downloadAmountText(ast), fontSize = 10.sp, color = GH.blue)
                                        }
                                    }
                                    IconButton({
                                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                        cm?.setPrimaryClip(android.content.ClipData.newPlainText(Res.t(R.string.csv_bfe68d5844), a.archive_download_url ?: ""))
                                        scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_2eb4d1e46b)) }
                                    }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                                    IconButton(onClick = {
                                        Toast.makeText(ctx, Res.t(R.string.dyn_7aa3428464, a.name), Toast.LENGTH_SHORT).show()
                                        Downloader.startDownload(ctx, a.archive_download_url ?: return@IconButton, "${a.name}.zip", Cfg.token, useMirror = false,
                                            expectedSize = a.size_in_bytes,
                                            onDone = { },
                                            onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                                    }) { Icon(Icons.Filled.Download, null, Modifier.size(18.dp), tint = GH.blue) }
                                    IconButton(onClick = { confirmDelArtifact = a }) {
                                        Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red)
                                    }
                                }
                                Divider1()
                            }
                        }
                        item {
                            Text(Res.t(R.string.dyn_41a4961897, jobs.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(14.dp, 8.dp))
                        }
                        items(jobs, key = { "${it.id}-${it.name}" }) { job ->
                            Column(Modifier.fillMaxWidth().clickable { expanded = if (expanded == job.id) null else job.id }.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(9.dp).clip(RoundedCornerShape(5.dp)).background(GH.statusColor(job.status, job.conclusion)))
                                    Spacer(Modifier.width(7.dp))
                                    Text(job.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f),
                                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    val jobLive = isLiveStatus(job.status)
                                    LiveDurationText(
                                        startIso = job.started_at,
                                        endIso = job.completed_at,
                                        active = jobLive,
                                        fontSize = 10.sp,
                                        color = if (jobLive) GH.yellow else MaterialTheme.colorScheme.onSurfaceVariant,
                                        prefix = if (jobLive) Res.t(R.string.csv_1d79b3a758) else ""
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text("${job.status}${job.conclusion?.let { " · $it" } ?: ""} · ${job.runner_name ?: ""}",
                                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (expanded == job.id) {
                                    Spacer(Modifier.height(8.dp))
                                    job.steps?.forEach { s ->
                                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).clickable {
                                            stepSel = job to s
                                            stepLog = ""; stepLogError = null; stepLogLoading = true
                                            scope.launch {
                                                try { stepLog = Api.stepLogText(owner, name, job.id, s.number, s.name, s.started_at, s.completed_at) }
                                                catch (e: Exception) { stepLogError = e.message }
                                                stepLogLoading = false
                                            }
                                        }.padding(vertical = 5.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Box(Modifier.size(7.dp).clip(RoundedCornerShape(4.dp))
                                                .background(GH.statusColor(s.status, s.conclusion)))
                                            Spacer(Modifier.width(6.dp))
                                            Text("${s.number}. ${s.name}", fontSize = 11.sp, modifier = Modifier.weight(1f),
                                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            val stepLive = s.status != "completed" && s.completed_at.isNullOrBlank()
                                            LiveDurationText(
                                                startIso = s.started_at,
                                                endIso = s.completed_at,
                                                active = stepLive,
                                                fontSize = 9.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (job.steps.isNullOrEmpty()) Text(Res.t(R.string.csv_b898b7ca22), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Spacer(Modifier.height(6.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = {
                                            Toast.makeText(ctx, Res.t(R.string.csv_7300b5df80), Toast.LENGTH_SHORT).show()
                                            Downloader.startDownload(ctx,
                                                "https://api.github.com/repos/$owner/$name/actions/jobs/${job.id}/logs",
                                                "job-${job.id}-${job.name.take(12)}.log", Cfg.token, useMirror = false,
                                                source = Res.t(R.string.csv_b68a831e2d), repo = "$owner/$name",
                                                onDone = { },
                                                onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                                        }) { Icon(Icons.Filled.Download, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_4be7726f46), fontSize = 10.sp) }
                                        OutlinedButton(onClick = {
                                            val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText(Res.t(R.string.csv_34b4c5acb1),
                                                "https://api.github.com/repos/$owner/$name/actions/jobs/${job.id}/logs"))
                                            scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_0c5e400948)) }
                                        }) { Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_879058ce06), fontSize = 10.sp) }
                                    }
                                }
                            }
                            Divider1()
                        }
                        item { Spacer(Modifier.height(30.dp)) }
                    }
                }
            }
        }
    }

    if (confirmDelRun) {
        AlertDialog(
            onDismissRequest = { confirmDelRun = false },
            title = { Text(Res.t(R.string.csv_c9b2b78830), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.csv_83eb1d53ef), fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelRun = false
                    scope.launch {
                        try { Api.deleteRun(owner, name, runId); snackbar.showSnackbar(Res.t(R.string.csv_af21d1368e)); nav.popBackStackSafe() }
                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmDelRun = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
    confirmDelArtifact?.let { art ->
        AlertDialog(
            onDismissRequest = { confirmDelArtifact = null },
            title = { Text(Res.t(R.string.artifact_delete_title), fontSize = 15.sp) },
            text = { Text(art.name, fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelArtifact = null
                    scope.launch {
                        try { Api.deleteArtifact(owner, name, art.id); load() }
                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_fc4d4c7bed, e.message)) }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmDelArtifact = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    stepSel?.let { (job, step) ->
        AlertDialog(
            onDismissRequest = { stepSel = null },
            title = { Text(Res.t(R.string.dyn_1641fb8199, step.number, step.name), fontSize = 14.sp) },
            text = {
                Column(Modifier.heightIn(max = 420.dp)) {
                    Text("${step.status}${step.conclusion?.let { " · $it" } ?: ""} · ${durationText(step.started_at, step.completed_at)}",
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    when {
                        stepLogLoading -> LoadingBox(Res.t(R.string.csv_a894a2b760))
                        stepLogError != null -> {
                            val em = messageOf(stepLogError)
                            val expired = em.contains("410") || em.contains("90 天") || em.contains("清理") ||
                                em.contains("90 days", true) || em.contains("cleaned", true) ||
                                em.contains("expired", true) || em.contains("gone", true)
                            Text(if (expired) em else Res.t(R.string.dyn_d458be7285, em), fontSize = 11.sp,
                                color = if (expired) MaterialTheme.colorScheme.onSurfaceVariant else GH.red)
                        }
                        stepLog.isBlank() -> Text(Res.t(R.string.csv_5efa66f681), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                            Text(stepLog, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Toast.makeText(ctx, Res.t(R.string.csv_7300b5df80), Toast.LENGTH_SHORT).show()
                    Downloader.startDownload(ctx,
                        "https://api.github.com/repos/$owner/$name/actions/jobs/${job.id}/logs",
                        "job-${job.id}-${job.name.take(12)}.log", Cfg.token, useMirror = false,
                                                source = Res.t(R.string.csv_b68a831e2d), repo = "$owner/$name",
                        onDone = { },
                        onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                }) { Text(Res.t(R.string.csv_8d01610144), fontSize = 12.sp) }
            },
            dismissButton = { TextButton({ stepSel = null }) { Text(Res.t(R.string.csv_b15d91274e)) } }
        )
    }
}
