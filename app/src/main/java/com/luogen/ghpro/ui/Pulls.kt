package com.luogen.ghpro.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Comment
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.gson.JsonObject
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Comment
import com.luogen.ghpro.data.PRFile
import com.luogen.ghpro.data.PullRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
fun PullListTab(nav: NavController, owner: String, name: String) {
    val scope = rememberCoroutineScope()
    val repoKey = "$owner/$name"
    var state by remember { mutableStateOf(UiCache.pullFilter[repoKey] ?: "open") }
    fun listKey() = "$owner/$name|$state"
    var list by remember { mutableStateOf(UiCache.repoPulls[listKey()] ?: emptyList()) }
    var loading by remember { mutableStateOf(list.isEmpty() && UiCache.pullSyncAt[listKey()] == null) }
    val listState = rememberLazyListState(
        UiCache.pullIndex[repoKey] ?: 0,
        UiCache.pullOffset[repoKey] ?: 0
    )
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    // 自动续拉的防重入：避免滑到底瞬间并发发出好几次同一个 page。
    var loadingMore by remember { mutableStateOf(false) }
    var showCreate by remember { mutableStateOf(false) }

    // 列表筛选、滚动位置跨详情返回保存；返回时不会又跳回“打开中”。
    DisposableEffect(repoKey) {
        onDispose {
            UiCache.pullFilter[repoKey] = state
            UiCache.pullIndex[repoKey] = listState.firstVisibleItemIndex
            UiCache.pullOffset[repoKey] = listState.firstVisibleItemScrollOffset
        }
    }
    LaunchedEffect(listState, repoKey) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                UiCache.pullFilter[repoKey] = state
                UiCache.pullIndex[repoKey] = i
                UiCache.pullOffset[repoKey] = o
            }
    }

    suspend fun load(p: Int, replace: Boolean, silent: Boolean = false) {
        if (p == 1 && !silent) loading = true
        try {
            val pg = Api.pulls(owner, name, state, p)
            list = if (replace) pg.items else list + pg.items
            hasNext = pg.hasNext; page = p
            if (replace) UiCache.repoPulls[listKey()] = list
            UiCache.pullSyncAt[listKey()] = System.currentTimeMillis()
            error = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { if (!silent) error = e.message }
        loading = false
    }
    LaunchedEffect(state) {
        UiCache.pullFilter[repoKey] = state
        val cached = UiCache.repoPulls[listKey()]
        val syncAt = UiCache.pullSyncAt[listKey()]
        list = cached.orEmpty()
        loading = cached == null && syncAt == null
        error = null
        // 缓存先秒开，进入页面立刻静默核对最新；不要因为“不到 30 秒”就显示旧列表。
        if (cached == null || syncAt == null) load(1, true)
        else load(1, true, silent = true)
    }
    LaunchedEffect(state) {
        while (isActive) {
            delay(2_000L)
            if (page == 1 && !loading) {
                val at = UiCache.pullSyncAt[listKey()] ?: 0L
                if (System.currentTimeMillis() - at >= 2_000L) runCatching { load(1, true, silent = true) }
            }
        }
    }

    // 滑到倒数第 3 条自动续拉，和议题列表一致。
    LaunchedEffect(listState, list.size, hasNext) {
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { last ->
                if (hasNext && !loadingMore && last >= list.size - 3) {
                    loadingMore = true
                    try { load(page + 1, false) } finally { loadingMore = false }
                }
            }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(selected = state == "open", onClick = {
                    if (state != "open") { state = "open"; UiCache.pullFilter[repoKey] = "open"; UiCache.pullIndex[repoKey] = 0; UiCache.pullOffset[repoKey] = 0; scope.launch { listState.scrollToItem(0) } }
                }, label = { Text(stringResource(R.string.filter_open), fontSize = 12.sp) })
                FilterChip(selected = state == "closed", onClick = {
                    if (state != "closed") { state = "closed"; UiCache.pullFilter[repoKey] = "closed"; UiCache.pullIndex[repoKey] = 0; UiCache.pullOffset[repoKey] = 0; scope.launch { listState.scrollToItem(0) } }
                }, label = { Text(stringResource(R.string.filter_closed), fontSize = 12.sp) })
                FilterChip(selected = state == "all", onClick = {
                    if (state != "all") { state = "all"; UiCache.pullFilter[repoKey] = "all"; UiCache.pullIndex[repoKey] = 0; UiCache.pullOffset[repoKey] = 0; scope.launch { listState.scrollToItem(0) } }
                }, label = { Text(stringResource(R.string.common_all), fontSize = 12.sp) })
            }
            Spacer(Modifier.width(8.dp))
            // 固定高度、单行不换字：不会再把整行撑成两行高，也不会把“新建 PR”挤成竖排
            FilledTonalButton(
                onClick = { showCreate = true },
                modifier = Modifier.height(32.dp),
                contentPadding = PaddingValues(horizontal = 9.dp, vertical = 0.dp)
            ) {
                Icon(Icons.Filled.Add, null, Modifier.size(15.dp))
                Spacer(Modifier.width(3.dp))
                Text(Res.t(R.string.csv_a5d8df21b5), fontSize = 11.sp, maxLines = 1, softWrap = false)
            }
        }
        when {
            loading && list.isEmpty() -> LoadingBox()
            error != null -> ErrorBox(error) { scope.launch { load(1, true) } }
            list.isEmpty() -> EmptyBox(Res.t(R.string.csv_ad02e196f3))
            else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                items(list, key = { it.id }) { pr ->
                    Column(Modifier.fillMaxWidth().clickable { nav.navigate("pr/$owner/$name/${pr.number}") }.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StateChip(pr.state, conclusion = if (pr.merged == true) "merged" else null)
                            Spacer(Modifier.width(6.dp))
                            Text(pr.title, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(4.dp))
                        Text("#${pr.number} · ${pr.user?.login} · ${timeAgo(pr.created_at)}",
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(3.dp))
                        Text(Res.t(R.string.dyn_e8bf69c52c, pr.head?.ref, pr.base?.ref, pr.additions, pr.deletions, pr.changed_files),
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Divider1()
                }
                if (hasNext) item {
                    TextButton(onClick = { scope.launch { load(page + 1, false) } }, modifier = Modifier.fillMaxWidth()) { Text(Res.t(R.string.csv_7728154995), fontSize = 12.sp) }
                }
            }
        }
    }
    if (showCreate) {
        CreatePrDialog(owner, name, { showCreate = false }) { pr ->
            UiCache.repoPulls.clear()
            showCreate = false
            nav.navigate("pr/$owner/$name/${pr.number}")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun PullDetailScreen(nav: NavController, owner: String, name: String, number: Int) {
    val scope = rememberCoroutineScope()
    var pr by remember { mutableStateOf<PullRequest?>(null) }
    var files by remember { mutableStateOf<List<PRFile>>(emptyList()) }
    var comments by remember { mutableStateOf<List<Comment>>(emptyList()) }
    var reviews by remember { mutableStateOf<List<JsonObject>>(emptyList()) }
    var reviewerDialog by remember { mutableStateOf(false) }
    var reviewDialog by remember { mutableStateOf(false) }
    var reviewEvent by remember { mutableStateOf("APPROVE") }
    var reviewBody by remember { mutableStateOf("") }
    var confirmMerge by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    // 发送中禁用按钮：网络慢时连点会重复发出两条相同的评论
    var sendingComment by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var mergeMethod by remember { mutableStateOf("merge") }
    val snackbar = remember { SnackbarHostState() }
    val commentBring = remember { BringIntoViewRequester() }
    LaunchedEffect(text) { if (text.isNotEmpty()) runCatching { commentBring.bringIntoView() } }

    suspend fun load() {
        try {
            pr = Api.pull(owner, name, number)
            files = runCatching { Api.prFiles(owner, name, number) }.getOrDefault(emptyList())
            comments = runCatching { Api.prComments(owner, name, number) }.getOrDefault(emptyList())
            reviews = runCatching { Api.prReviews(owner, name, number) }.getOrDefault(emptyList())
            error = null
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
        loading = false
    }
    LaunchedEffect(number) { load() }
    LaunchedEffect(number) {
        while (isActive) {
            delay(2_000L)
            if (!busy) runCatching { load() }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clickable { nav.navigate("repo/$owner/$name") }) {
                        Text(Res.t(R.string.dyn_3b705f3b75, number), fontSize = 15.sp, maxLines = 1, softWrap = false)
                        Text("$owner/$name", fontSize = 10.sp, color = GH.blue, maxLines = 1,
                            softWrap = false, overflow = TextOverflow.Ellipsis)
                    }
                },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
            when {
                loading -> LoadingBox()
                error != null -> ErrorBox(error) { scope.launch { load() } }
                pr != null -> {
                    val canPush = UiCache.repoData["$owner/$name"]?.permissions?.let { it.push || it.admin } == true
                    val canClosePr = canPush || pr!!.user?.login == Cfg.login
                    // 整页一起滚：顶部标题/合并按钮保留，向下滑后改动文件与评论占满屏幕。
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface)
                        .padding(horizontal = 14.dp, vertical = 6.dp)) {
                        Text(pr!!.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(5.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StateChip(pr!!.state, conclusion = if (pr!!.merged == true) "merged" else null)
                            Spacer(Modifier.width(8.dp))
                            Text("${pr!!.user?.login} · ${timeAgo(pr!!.created_at)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (pr!!.draft) { Spacer(Modifier.width(5.dp)); TinyTag(Res.t(R.string.csv_22b4334f91), GH.yellow) }
                        }
                        val waiting = pr!!.requested_reviewers.orEmpty().map { it.login ?: "" }.filter { it.isNotBlank() }
                        if (waiting.isNotEmpty()) {
                            Text(Res.t(R.string.pulls_review_waiting, waiting.joinToString("、")), fontSize = 10.sp, color = GH.blue)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("${pr!!.head?.ref} → ${pr!!.base?.ref}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (pr!!.state == "open") {
                                if (canPush) listOf("merge" to Res.t(R.string.csv_bd81577a6f), "squash" to Res.t(R.string.csv_6612548ad8), "rebase" to Res.t(R.string.csv_55e86627db)).forEach { (k, v) ->
                                    FilterChip(selected = mergeMethod == k, onClick = { mergeMethod = k },
                                        label = { Text(v, fontSize = 10.sp) })
                                }
                                val mergeable = pr!!.mergeable != false
                                if (canPush) Button(enabled = !busy && mergeable, onClick = { confirmMerge = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Icon(Icons.Filled.CallMerge, null, Modifier.size(16.dp)); Text(Res.t(R.string.csv_bd81577a6f), fontSize = 12.sp) }
                                if (!mergeable) Text(Res.t(R.string.pr_conflict), fontSize = 10.sp, color = GH.red)
                                if (canClosePr) OutlinedButton(enabled = !busy, onClick = {
                                    scope.launch {
                                        busy = true
                                        try { Api.closePr(owner, name, number); snackbar.showSnackbar(Res.t(R.string.csv_9c58505de3)); load() }
                                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                                        busy = false
                                    }
                                }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(Res.t(R.string.csv_b15d91274e), fontSize = 12.sp) }
                                OutlinedButton(onClick = { reviewBody = ""; reviewEvent = "APPROVE"; reviewDialog = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(Res.t(R.string.csv_7a712b9a45), fontSize = 12.sp) }
                                OutlinedButton(onClick = { reviewerDialog = true },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(Res.t(R.string.csv_2d1d2eced9), fontSize = 12.sp) }
                            } else {
                                if (canClosePr) OutlinedButton(onClick = {
                                    scope.launch {
                                        try { Api.reopenPr(owner, name, number); load() }
                                        catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                                    }
                                }, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) { Text(Res.t(R.string.csv_72db77a071), fontSize = 12.sp) }
                            }
                        }
                    }
                    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                        TranslateBlock(pr!!.body ?: Res.t(R.string.csv_d496aef938),
                            style = androidx.compose.ui.text.TextStyle(fontSize = 13.sp, lineHeight = 19.sp),
                            auto = Cfg.translateAuto)
                        Spacer(Modifier.height(12.dp))
                        Text(Res.t(R.string.dyn_cd1eadf97e, files.size, pr!!.additions, pr!!.deletions), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        files.forEach { f ->
                            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TinyTag(f.status ?: "modified", if (f.status == "added") GH.green else GH.orange)
                                    Spacer(Modifier.width(6.dp))
                                    Text(f.filename, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("+${f.additions} −${f.deletions}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                f.patch?.takeIf { it.isNotBlank() }?.let { p ->
                                    Spacer(Modifier.height(3.dp))
                                    Text(p.take(1200), fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                                        lineHeight = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            Divider1()
                        }
                        if (reviews.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text(Res.t(R.string.dyn_1c1f24d8dd, reviews.size), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            reviews.forEach { r ->
                                val u = r.getAsJsonObject("user")?.get("login")?.asString ?: "reviewer"
                                val state = r.get("state")?.asString ?: ""
                                val body = r.get("body")?.asString ?: ""
                                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                    TinyTag(state.ifBlank { "REVIEW" }, if (state == "APPROVED") GH.green else GH.blue)
                                    Spacer(Modifier.width(6.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text("$u · ${timeAgo(r.get("submitted_at")?.asString)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        if (body.isNotBlank()) Text(body, fontSize = 12.sp, lineHeight = 18.sp)
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(Res.t(R.string.dyn_07896f8239, comments.size), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        comments.forEach { c ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                                Avatar(c.user?.avatar_url, 24)
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${c.user?.login} · ${timeAgo(c.created_at)}", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(c.body ?: "", fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth()
                            .bringIntoViewRequester(commentBring)
                            .onFocusChanged { if (it.isFocused) scope.launch { runCatching { commentBring.bringIntoView() } } },
                            label = { Text(Res.t(R.string.csv_d778db2bb6)) }, minLines = 2)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(enabled = text.isNotBlank() && !sendingComment, onClick = {
                                if (sendingComment) return@TextButton
                                sendingComment = true
                                scope.launch {
                                    try {
                                        Api.addComment(owner, name, number, text)
                                        text = ""; load(); snackbar.showSnackbar(Res.t(R.string.csv_93d159228b))
                                    } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                                    finally { sendingComment = false }
                                }
                            }) { Icon(Icons.Filled.Send, null, Modifier.size(16.dp)); Text(Res.t(R.string.csv_1535fcfa4c)) }
                        }
                        Spacer(Modifier.height(24.dp))
                    }
                    }
                }
            }
        }
    }
    if (reviewerDialog) {
        var login by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) reviewerDialog = false },
            title = { Text(Res.t(R.string.csv_2d1d2eced9), fontSize = 15.sp) },
            text = {
                Column {
                    Text(Res.t(R.string.csv_51f5364ce8), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedTextField(login, { login = it }, label = { Text("reviewer") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && login.isNotBlank(), onClick = {
                    busy = true
                    scope.launch {
                        try {
                            Api.requestReviewers(owner, name, number, login.split(',', '，').map { it.trim() })
                            reviewerDialog = false
                            snackbar.showSnackbar(Res.t(R.string.csv_82bd6a9dee))
                            load()
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                        finally { busy = false }
                    }
                }) { Text(if (busy) Res.t(R.string.csv_0881570719) else Res.t(R.string.csv_4f02d2efe0)) }
            },
            dismissButton = { TextButton({ if (!busy) reviewerDialog = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    if (confirmMerge) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmMerge = false },
            title = { Text(Res.t(R.string.pr_merge_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.pr_merge_body), fontSize = 13.sp) },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    scope.launch {
                        busy = true
                        try {
                            Api.mergePr(owner, name, number, null, mergeMethod)
                            confirmMerge = false
                            snackbar.showSnackbar(Res.t(R.string.csv_1b613d3159))
                            load()
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_9801645a51, e.message)) }
                        busy = false
                    }
                }) { Text(Res.t(R.string.action_confirm)) }
            },
            dismissButton = { TextButton({ if (!busy) confirmMerge = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    if (reviewDialog) {
        var rBusy by remember { mutableStateOf(false) }
        val reviewEvents = listOf(
            "APPROVE" to Res.t(R.string.csv_7a712b9a45),
            "REQUEST_CHANGES" to Res.t(R.string.pr_review_changes),
            "COMMENT" to Res.t(R.string.pr_review_comment)
        )
        AlertDialog(
            onDismissRequest = { if (!rBusy) reviewDialog = false },
            title = { Text(Res.t(R.string.pr_review_title), fontSize = 15.sp) },
            text = {
                Column {
                    reviewEvents.forEach { (evt, label) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = reviewEvent == evt, onClick = { reviewEvent = evt })
                            Text(label, fontSize = 13.sp)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        reviewBody, { reviewBody = it },
                        label = { Text(Res.t(R.string.pr_review_body)) },
                        minLines = 2, modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(enabled = !rBusy, onClick = {
                    rBusy = true
                    scope.launch {
                        try {
                            Api.prReview(owner, name, number, reviewEvent, reviewBody.ifBlank { null })
                            reviewDialog = false
                            snackbar.showSnackbar(Res.t(R.string.csv_337737f5ae))
                            load()
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                        rBusy = false
                    }
                }) { Text(Res.t(R.string.action_confirm)) }
            },
            dismissButton = { TextButton({ if (!rBusy) reviewDialog = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePrDialog(owner: String, name: String, onDismiss: () -> Unit, onCreated: (PullRequest) -> Unit) {
    val scope = rememberCoroutineScope()
    val login = Cfg.login
    var useFork by remember { mutableStateOf(login != null && login != owner) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var base by remember { mutableStateOf(UiCache.repoData["$owner/$name"]?.default_branch ?: "main") }
    var headBranch by remember { mutableStateOf("") }
    var draft by remember { mutableStateOf(false) }
    var baseBranches by remember { mutableStateOf<List<String>>(emptyList()) }
    var headBranches by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val headOwner = if (useFork) (login ?: owner) else owner

    LaunchedEffect(owner, name) {
        runCatching { Api.branches(owner, name) }.onSuccess { baseBranches = it.map { b -> b.name } }
    }
    LaunchedEffect(headOwner, useFork) {
        runCatching { Api.branches(headOwner, name) }.onSuccess { headBranches = it.map { b -> b.name } }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(Res.t(R.string.csv_76ee3d7e23), fontSize = 15.sp) },
        text = {
            Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                Text(Res.t(R.string.dyn_bc6d47c258, owner, name), fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !useFork, onClick = { useFork = false }, label = { Text(Res.t(R.string.csv_539e02efe7), fontSize = 10.sp) })
                    if (login != null && login != owner) {
                        FilterChip(selected = useFork, onClick = { useFork = true }, label = { Text(Res.t(R.string.dyn_bbd4af377d, login), fontSize = 10.sp) })
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(base, { base = it.trim() }, Modifier.fillMaxWidth(),
                    label = { Text(Res.t(R.string.csv_b9132435c8)) }, singleLine = true)
                if (baseBranches.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        baseBranches.take(12).forEach { b ->
                            FilterChip(selected = base == b, onClick = { base = b }, label = { Text(b, fontSize = 9.sp) })
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                Spacer(Modifier.height(4.dp))
                OutlinedTextField(headBranch, { headBranch = it.trim() }, Modifier.fillMaxWidth(),
                    label = { Text(if (useFork) Res.t(R.string.dyn_1afca9fe4d, headOwner) else Res.t(R.string.csv_917b6e69bb)) }, singleLine = true)
                if (headBranches.isNotEmpty()) {
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        headBranches.take(12).forEach { b ->
                            FilterChip(selected = headBranch == b, onClick = { headBranch = b }, label = { Text(b, fontSize = 9.sp) })
                            Spacer(Modifier.width(4.dp))
                        }
                    }
                }
                if (useFork) Text(Res.t(R.string.dyn_8012a2d714, headOwner, headBranch),
                    fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(title, { title = it }, Modifier.fillMaxWidth(),
                    label = { Text(Res.t(R.string.csv_32c65d8d74)) }, singleLine = true)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(body, { body = it }, Modifier.fillMaxWidth(),
                    label = { Text(Res.t(R.string.csv_87bd675f4b)) }, minLines = 3, maxLines = 8)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Res.t(R.string.csv_25dff498e3), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = draft, onCheckedChange = { draft = it })
                }
                error?.let { Text(it, fontSize = 11.sp, color = GH.red) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && title.isNotBlank() && base.isNotBlank() && headBranch.isNotBlank(), onClick = {
                scope.launch {
                    busy = true; error = null
                    try {
                        val head = if (useFork) "$headOwner:$headBranch" else headBranch
                        val pr = Api.createPull(owner, name, title.trim(), head, base.trim(), body.trim(), draft)
                        onCreated(pr)
                    } catch (e: Exception) {
                        error = Res.t(R.string.dyn_d832132e6d, e.message)
                    }
                    busy = false
                }
            }) { Text(if (busy) Res.t(R.string.csv_93134eeefe) else Res.t(R.string.csv_30509e2233), fontSize = 12.sp) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text(Res.t(R.string.csv_625fb26b4b)) } }
    )
}
