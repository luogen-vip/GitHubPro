package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.content.ClipData
import android.content.Intent
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.MobileDaily
import com.luogen.ghpro.download.DlRecord
import com.luogen.ghpro.download.Downloader
import com.luogen.ghpro.util.FileThumb
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.io.File

/** 是否和今天同一天（按本地时区）。 */
private fun isToday(ms: Long): Boolean {
    if (ms <= 0L) return false
    val cal = java.util.Calendar.getInstance()
    val todayStart = cal.apply {
        set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
        set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    return ms >= todayStart
}

private val CATS = listOf(
    "全部" to R.string.csv_a8b0c20416, "应用" to R.string.csv_5b0520a9bf,
    "图片" to R.string.csv_20def79426, "视频" to R.string.csv_7fcf42edf5,
    "音频" to R.string.csv_726dd5df43, "压缩包" to R.string.csv_c806d0fa38,
    "镜像" to R.string.csv_3477228591, "文档" to R.string.csv_32536950c0,
    "代码" to R.string.csv_06e004ef21, "数据" to R.string.csv_0d83078816,
    "字体" to R.string.csv_8456bc40d4, "3D模型" to R.string.csv_0744d2b8c4,
    "种子" to R.string.csv_742049067f, "其他" to R.string.csv_0d98c74797
)

/**
 * 未完成状态（下载中 / 失败 / 已取消）也要能复制链接、分享、跳到来源仓库。
 *
 * 理由很实际：下载慢的时候用户很可能想把链接拿到别的工具去下，或者去仓库页看看
 * 这个文件是谁发的、有没有更新的版本。之前这几颗按钮只在「下载完成」的记录上出现，
 * 正在下的那一条反而什么都没有，只能干等。
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun DlQuickActions(name: String, url: String?, onLocateRepo: (String) -> Unit) {
    val ctx = LocalContext.current
    val repo = Downloader.repoOf(name)
    if (repo.isNullOrBlank() && url.isNullOrBlank()) return
    FlowRow(Modifier.fillMaxWidth().padding(top = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!repo.isNullOrBlank()) {
            TextButton({ onLocateRepo(repo) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Filled.OpenInNew, null, Modifier.size(14.dp))
                Text(Res.t(R.string.csv_c759f298c7), fontSize = 11.sp)
            }
        }
        if (!url.isNullOrBlank()) {
            TextButton({ copyText(ctx, url) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp))
                Text(Res.t(R.string.csv_879058ce06), fontSize = 11.sp)
            }
            TextButton({
                // 分享带文件名，别人一眼知道是什么；链接放在第二行。
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "$name\n$url")
                }
                runCatching { ctx.startActivity(Intent.createChooser(send, Res.t(R.string.dl_share))) }
            }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Icon(Icons.Filled.Share, null, Modifier.size(14.dp))
                Text(Res.t(R.string.dl_share), fontSize = 11.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadsScreen(nav: NavController) {
    val ctx = LocalContext.current
    val ver by Downloader.historyVersion.collectAsState()
    val states by Downloader.state.collectAsState()
    val active = states.values.filter { it.active }
        .sortedByDescending { Downloader.startedAtOf(it.fileName) }
    val failed = states.values.filter { !it.active && it.status == "失败" }
    val cancelled = states.values.filter { !it.active && it.status == "已取消" }
    var cat by rememberSaveable { mutableStateOf("全部") }
    var q by rememberSaveable { mutableStateOf("") }
    // 搜索对“正在下载 / 失败 / 已取消”同样生效：只搜下载好的记录，找不到正在下的那份就没意义。
    val qq = q.trim()
    fun matches(name: String): Boolean = qq.isEmpty() || name.contains(qq, true)
    val activeShown = if (qq.isEmpty()) active else active.filter { matches(it.fileName) }
    val failedShown = if (qq.isEmpty()) failed else failed.filter { matches(it.fileName) }
    val cancelledShown = if (qq.isEmpty()) cancelled else cancelled.filter { matches(it.fileName) }
    var list by remember { mutableStateOf<List<DlRecord>>(emptyList()) }
    // 今日移动数据用量：走系统 TrafficStats（含浏览/图片/轮询/下载），定时刷新才跟得上实时消耗。
    var todayMobile by remember { mutableStateOf(-1L) }
    LaunchedEffect(Unit) {
        while (true) {
            todayMobile = MobileDaily.todayBytes(ctx)
            delay(2_000L)
        }
    }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState(UiCache.downloadsIndex, UiCache.downloadsOffset)
    var restored by remember { mutableStateOf(false) }
    var pendingScroll by remember { mutableStateOf<String?>(null) }
    val showTop by remember { derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 40 } }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(ver) { list = Downloader.history(ctx) }

    // 首次真实数据到齐后再恢复位置：列表为空时直接恢复会被 LazyColumn 夹到 0。
    LaunchedEffect(list.size) {
        if (!restored && list.isNotEmpty()) {
            if (UiCache.downloadsIndex > 0 || UiCache.downloadsOffset > 0) {
                listState.scrollToItem(UiCache.downloadsIndex, UiCache.downloadsOffset)
            }
            restored = true
        }
    }
    // 点“重新下载”后，等真实下载状态出现，再精确滚到那一条的进度条。
    LaunchedEffect(activeShown.map { it.fileName }, pendingScroll) {
        val target = pendingScroll ?: return@LaunchedEffect
        val idx = activeShown.indexOfFirst { it.fileName == target }
        if (idx >= 0) {
            // 列表第一项就是最新下载的进度（“正在下载 N”已经移到列表外，不占可滚动位置）。
            listState.scrollToItem(idx, 0)
            // 新条目第一次测量高度后可能产生 1~2dp 的位置修正，下一帧再钉一次，避免还能向上滑一小点。
            withFrameNanos { }
            listState.scrollToItem(idx, 0)
            pendingScroll = null
        }
    }
    // 下载完成时那条从“正在下载”移到历史第一条，列表会整块上移一格，看起来像“跳到第二个”。
    // 用户本来停在顶部（正在看这条进度）时，把视口钉回最顶，完成结果就落在原来的位置。
    LaunchedEffect(list.firstOrNull()?.id) {
        withFrameNanos { }
        if (listState.firstVisibleItemIndex <= 1 && listState.firstVisibleItemScrollOffset < 8) {
            listState.scrollToItem(0, 0)
        }
    }
    // 滚动位置实时存到内存：点“定位仓库”离开页面、再返回，仍停在刚才那一条。
    LaunchedEffect(listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                UiCache.downloadsIndex = index
                UiCache.downloadsOffset = offset
            }
    }

    fun copy(text: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(Res.t(R.string.csv_bfe68d5844), text))
        Toast.makeText(ctx, Res.t(R.string.csv_c6c1f1ff15), Toast.LENGTH_SHORT).show()
    }

    /**
     * 所有“重新下载 / 断点重试 / 继续下载”都走这里：
     * 先把目标文件名记为待定位，再启动任务；任务状态一出现就滚到它的进度条。
     */
    fun startAndLocate(name: String, start: () -> Unit) {
        val key = Downloader.sanitize(name)
        Downloader.touchStarted(key)
        pendingScroll = key
        start()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (showTop) SmallFab { scope.launch { listState.animateScrollToItem(0) } }
        },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(Res.t(R.string.csv_0d3b071f34), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Text(Res.t(R.string.dyn_7b69939d28, list.size), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    IconButton({ list = Downloader.history(ctx); Toast.makeText(ctx, Res.t(R.string.csv_9b1c547b34), Toast.LENGTH_SHORT).show() }) { Icon(Icons.Filled.Refresh, Res.t(R.string.csv_694fc5efa9)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            // 下载记录一多，凭分类翻很难找；这里按文件名 / 仓库 / 发行版 / 来源直接搜。
            // 复用搜索页那个紧凑搜索条：40dp 高、单行不换行，不再占掉小半屏。
            Box(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 2.dp)) {
                RoundedSearchField(
                    value = q,
                    onValueChange = { q = it },
                    hint = Res.t(R.string.dl_search_hint),
                    onClear = { q = "" }
                )
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CATS.forEach { (key, label) ->
                    FilterChip(selected = cat == key, onClick = { cat = key }, label = { Text(Res.t(label), fontSize = 11.sp) })
                }
            }
            val query = q.trim()
            val catList = if (cat == "全部") list else list.filter { Downloader.categoryOf(it.name) == cat }
            val shown = if (query.isEmpty()) catList else catList.filter {
                it.name.contains(query, true) ||
                    it.repo?.contains(query, true) == true ||
                    it.release?.contains(query, true) == true ||
                    it.source.contains(query, true)
            }
            val mobileFiles = list.filter { it.mobileBytes > 0 }
            val mobileTotal = mobileFiles.sumOf { it.mobileBytes }
            // 系统不给按网络类型统计时（todayMobile < 0），退回按今天完成的下载记录合计，宁可少算也不乱显示。
            val todayFromDl = list.filter { it.mobileBytes > 0 && isToday(it.time) }.sumOf { it.mobileBytes }
            // 系统口径（含浏览）和今天下载记录合计取大的：个别机型拿不到按网络类型统计时不至于显示成 0。
            val todayShown = if (todayMobile >= 0) maxOf(todayMobile, todayFromDl) else todayFromDl
            if (mobileTotal > 0 || todayShown > 0) {
                // 用一整段文字而不是 Row+weight 拼：10sp 一行放不下时自然折到第二行，
                // 不会再出现“被压成 0 宽、撑出大片空白”的排版事故。
                val tip = buildString {
                    if (mobileTotal > 0) {
                        append(Res.t(R.string.dyn_d1f2c731c7, mobileFiles.size, humanSize(mobileTotal)))
                        append("   ")
                    }
                    append(Res.t(R.string.dl_mobile_today, humanSize(todayShown)))
                }
                Text(tip, fontSize = 10.sp, color = GH.yellow, lineHeight = 14.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp))
            }
            // 这条固定在列表外：列表第一项就是最新下载的进度条，定位后上方没有可滚动的标题，
            // 不会再出现“已经到最顶部了，还能向上滑一小点”的感觉。
            if (activeShown.isNotEmpty()) {
                Text(Res.t(R.string.dyn_be5bcb07ca, activeShown.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp))
            }
            LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    if (activeShown.isNotEmpty()) {
                        items(activeShown, key = { "active-${it.fileName}" }) { d ->
                            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TinyTag(Res.t(R.string.csv_fb852fc6cc), GH.blue)
                                    Spacer(Modifier.width(6.dp))
                                    Text(d.fileName, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(if (d.total > 0) "${d.percent}%" else downloadStatusText(d.status), fontSize = 11.sp, color = GH.blue)
                                    TextButton({
                                        Downloader.cancelDownload(d.fileName)
                                        Toast.makeText(ctx, Res.t(R.string.csv_06e7e16955), Toast.LENGTH_SHORT).show()
                                    }, contentPadding = PaddingValues(horizontal = 6.dp)) {
                                        Text(Res.t(R.string.csv_84fac4675b), fontSize = 11.sp, color = GH.red,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    TextButton({
                                        val ok = Downloader.cancelAndDelete(ctx, d.fileName)
                                        Toast.makeText(ctx,
                                            if (ok) Res.t(R.string.csv_7623d835e7) else Res.t(R.string.csv_a5fd7925d3),
                                            Toast.LENGTH_SHORT).show()
                                    }, contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        Text(Res.t(R.string.csv_7327966572), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { if (d.total > 0) d.percent / 100f else 0f },
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                )
                                Text(downloadAmountText(d), fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                val mirrorHost = d.mirrorUsed
                                    ?.takeIf { it != d.url }
                                    ?.let { runCatching { java.net.URI(it).host }.getOrNull() }
                                Text(listOfNotNull(
                                    downloadStatusText(d.status),
                                    d.speed.takeIf { it > 0 }?.let { humanSize(it) + "/s" },
                                    d.threads.takeIf { it > 0 }?.let { n -> if (n > 1) Res.t(R.string.dyn_98581084fe, n) else Res.t(R.string.csv_98de9c715d) },
                                    mirrorHost?.let { Res.t(R.string.dyn_a221929911, it) },
                                    d.mobileBytes.takeIf { it > 0 }?.let { Res.t(R.string.dyn_ac378476b1, humanSize(it)) },
                                    Downloader.repoOf(d.fileName)
                                ).joinToString(" · "),
                                    fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                DlQuickActions(d.fileName, d.url) { repo ->
                                    UiCache.downloadsIndex = listState.firstVisibleItemIndex
                                    UiCache.downloadsOffset = listState.firstVisibleItemScrollOffset
                                    nav.navigate("repo/$repo")
                                }
                            }
                        }
                    }
                    if (failedShown.isNotEmpty()) {
                        item {
                            Text(Res.t(R.string.dyn_d82566fe26, failedShown.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = GH.red)
                        }
                        items(failedShown, key = { "failed-${it.fileName}" }) { d ->
                            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TinyTag(Res.t(R.string.csv_acd5cb847a), GH.red)
                                    Spacer(Modifier.width(6.dp))
                                    Text(d.fileName, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(if (d.done > 0) Res.t(R.string.dyn_bf64e103fb, humanSize(d.done)) else "", fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                d.error?.let {
                                    Text(it, fontSize = 10.sp, color = GH.red, maxLines = 3, overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 3.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!d.url.isNullOrBlank()) TextButton({
                                        startAndLocate(d.fileName) {
                                            Downloader.startDownload(ctx, d.url!!, d.fileName, Cfg.token, d.useMirror,
                                                source = Res.t(R.string.csv_5ef6661f79), expectedSize = d.total)
                                        }
                                        Toast.makeText(ctx, Res.t(R.string.csv_8f0b08285f), Toast.LENGTH_SHORT).show()
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Filled.Refresh, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_f737cd28e3), fontSize = 11.sp)
                                    }
                                    TextButton({ Downloader.clearState(d.fileName) },
                                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text(Res.t(R.string.csv_7000dfc89c), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                DlQuickActions(d.fileName, d.url) { repo ->
                                    UiCache.downloadsIndex = listState.firstVisibleItemIndex
                                    UiCache.downloadsOffset = listState.firstVisibleItemScrollOffset
                                    nav.navigate("repo/$repo")
                                }
                            }
                            Divider1()
                        }
                    }
                    if (cancelledShown.isNotEmpty()) {
                        item {
                            Text(Res.t(R.string.dyn_8c91826c08, cancelledShown.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp), color = GH.yellow)
                        }
                        items(cancelledShown, key = { "cancel-${it.fileName}" }) { d ->
                            Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TinyTag(Res.t(R.string.csv_2111ccbb19), GH.yellow)
                                    Spacer(Modifier.width(6.dp))
                                    Text(d.fileName, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text(if (d.done > 0) Res.t(R.string.dyn_bf64e103fb, humanSize(d.done)) else "", fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (!d.url.isNullOrBlank()) TextButton({
                                        startAndLocate(d.fileName) {
                                            Downloader.startDownload(ctx, d.url!!, d.fileName, Cfg.token, d.useMirror,
                                                source = Res.t(R.string.csv_ab2d143731), expectedSize = d.total)
                                        }
                                        Toast.makeText(ctx, Res.t(R.string.csv_71a4d427c0), Toast.LENGTH_SHORT).show()
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Filled.Refresh, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_ab2d143731), fontSize = 11.sp)
                                    }
                                    TextButton({ Downloader.cancelAndDelete(ctx, d.fileName) },
                                        contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Text(Res.t(R.string.csv_a790208caf), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                DlQuickActions(d.fileName, d.url) { repo ->
                                    UiCache.downloadsIndex = listState.firstVisibleItemIndex
                                    UiCache.downloadsOffset = listState.firstVisibleItemScrollOffset
                                    nav.navigate("repo/$repo")
                                }
                            }
                            Divider1()
                        }
                    }
                    if (shown.isEmpty() && activeShown.isEmpty() && failedShown.isEmpty() && cancelledShown.isEmpty()) {
                        item { EmptyBox(if (query.isNotEmpty()) Res.t(R.string.dl_search_empty) else Res.t(R.string.csv_87541ed364)) }
                    }
                    items(shown, key = { it.id + it.time }) { r ->
                        val local = r.localPath?.let { File(it) }
                        // 连文件删除会把本地下载的文件一起删掉，不可恢复，必须先确认
                        var confirmDelFile by remember(r.id) { mutableStateOf(false) }
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // 安装包显示真实 App 图标、视频显示首帧、图片显示缩略图；
                                // 文件损坏或不是真正的安装包时不占位，退回原来的类型标签。
                                if (local != null && FileThumb.hasThumb(local.name)) {
                                    FileThumbIcon(local, 38.dp, 9.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                TinyTag(Downloader.categoryOf(r.name), GH.blue)
                                Spacer(Modifier.width(6.dp))
                                Text(r.name, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            }
                            Spacer(Modifier.height(3.dp))
                            Text(Res.t(R.string.dyn_87f78ed483, humanSize(r.size), timeAgo(java.time.Instant.ofEpochMilli(r.time).toString()), r.source), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (r.mobileBytes > 0) Text(Res.t(R.string.dyn_e10c6c59a0, humanSize(r.mobileBytes)), fontSize = 10.sp, color = GH.yellow)
                            if (!r.repo.isNullOrBlank() || !r.release.isNullOrBlank()) {
                                Text(Res.t(R.string.csv_313dfaf151) + listOfNotNull(r.repo, r.release).joinToString(" · "), fontSize = 10.sp, color = GH.blue,
                                    modifier = Modifier.clickable {
                                        UiCache.downloadsIndex = listState.firstVisibleItemIndex
                                        UiCache.downloadsOffset = listState.firstVisibleItemScrollOffset
                                        r.repo?.let { UiCache.repoTab[it] = if (!r.release.isNullOrBlank()) 5 else 1; nav.navigate("repo/$it") }
                                    })
                            }
                            Spacer(Modifier.height(6.dp))
                            FlowRow(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (local != null && local.exists()) {
                                    TextButton(onClick = {
                                        // APK 走安装器；图片/视频/文本在 App 内全屏预览，其余交系统
                                        PreviewBus.open(ctx, local)
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Filled.OpenInNew, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_d7098f5050), fontSize = 11.sp)
                                    }
                                }
                                if (!r.repo.isNullOrBlank()) {
                                    TextButton({
                                        UiCache.downloadsIndex = listState.firstVisibleItemIndex
                                        UiCache.downloadsOffset = listState.firstVisibleItemScrollOffset
                                        r.repo?.let { UiCache.repoTab[it] = if (!r.release.isNullOrBlank()) 5 else 1; nav.navigate("repo/$it") }
                                    }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                        Icon(Icons.Filled.OpenInNew, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_c759f298c7), fontSize = 11.sp)
                                    }
                                }
                                TextButton({ copy(r.url) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_879058ce06), fontSize = 11.sp)
                                }
                                TextButton({
                                    // 分享：链接可用时带上文件名一起发，别人一眼知道是什么；没有链接就只发文件名。
                                    val text = if (r.url.isNotBlank()) "${r.name}\n${r.url}" else r.name
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, text)
                                    }
                                    runCatching { ctx.startActivity(Intent.createChooser(send, Res.t(R.string.dl_share))) }
                                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Icon(Icons.Filled.Share, null, Modifier.size(14.dp)); Text(Res.t(R.string.dl_share), fontSize = 11.sp)
                                }
                                TextButton({
                                    // 先记目标再启动，避免状态先出现、pendingScroll 后赋值而错过定位。
                                    startAndLocate(r.name) {
                                        Downloader.retryDownload(ctx, r, onDone = { })
                                    }
                                    Toast.makeText(ctx, Res.t(R.string.csv_6c9bb9b3b0), Toast.LENGTH_SHORT).show()
                                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Icon(Icons.Filled.Download, null, Modifier.size(14.dp)); Text(Res.t(R.string.csv_754569beed), fontSize = 11.sp)
                                }
                            }
                            FlowRow(Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                TextButton({
                                    Downloader.removeRecord(ctx, r.id, false)
                                    Toast.makeText(ctx, Res.t(R.string.csv_f3b07ee4c7), Toast.LENGTH_SHORT).show()
                                }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Text(Res.t(R.string.csv_a790208caf), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                TextButton({ confirmDelFile = true },
                                    contentPadding = PaddingValues(horizontal = 8.dp)) {
                                    Icon(Icons.Filled.Delete, null, Modifier.size(14.dp), tint = GH.red)
                                    Text(Res.t(R.string.csv_d74f76a1db), fontSize = 11.sp, color = GH.red)
                                }
                            }
                            if (confirmDelFile) {
                                AlertDialog(
                                    onDismissRequest = { confirmDelFile = false },
                                    title = { Text(Res.t(R.string.dl_delete_file_title), fontSize = 15.sp) },
                                    text = { Text(Res.t(R.string.dl_delete_file_text, r.name), fontSize = 12.sp) },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            confirmDelFile = false
                                            val ok = Downloader.removeRecord(ctx, r.id, true)
                                            Toast.makeText(ctx,
                                                if (ok) Res.t(R.string.csv_370888fb8e) else Res.t(R.string.csv_5672958735),
                                                Toast.LENGTH_SHORT).show()
                                        }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
                                    },
                                    dismissButton = { TextButton({ confirmDelFile = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
                                )
                            }
                        }
                        Divider1()
                    }
                }
        }
    }
}
