package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.content.ClipData
import android.content.ClipboardManager
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.*
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luogen.ghpro.data.Reader
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Asset
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.Release
import com.luogen.ghpro.download.Downloader
import com.luogen.ghpro.util.FileThumb
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/** 取文件类型后缀；tar.gz 这类复合后缀保留完整，避免只显示 GZ。 */
private fun assetExt(name: String): String? {
    val clean = name.trim()
    val lower = clean.lowercase()
    listOf("tar.gz", "tar.xz", "tar.bz2", "tar.zst").firstOrNull { lower.endsWith(".$it") }?.let { return it.uppercase() }
    val dot = clean.lastIndexOf('.')
    if (dot <= 0 || dot >= clean.lastIndex) return null
    val ext = clean.substring(dot + 1).trim()
    if (ext.isBlank() || ext.length > 12 || ext.any { !it.isLetterOrDigit() }) return null
    return ext.uppercase()
}

@Composable
private fun AssetTypeTag(name: String) {
    val ext = assetExt(name)
    if (ext != null) {
        val color = when (ext) {
            "APK", "AAB" -> GH.green
            "ZIP", "7Z", "RAR", "TAR", "GZ", "XZ", "ZST", "TAR.GZ", "TAR.XZ", "TAR.BZ2", "TAR.ZST" -> GH.yellow
            "IMG", "ISO", "DMG", "BIN" -> GH.purple
            "PDF" -> GH.red
            "TXT", "MD", "JSON", "XML", "YAML", "YML", "CSV", "LOG" -> GH.blue
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        TinyTag(ext, color)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ReleasesTab(owner: String, name: String, repo: Repo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val cacheKey = "$owner/$name"
    var list by remember { mutableStateOf(UiCache.repoReleases[cacheKey] ?: emptyList()) }
    var loading by remember { mutableStateOf(list.isEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableStateOf(1) }
    var hasNext by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var expanded by rememberSaveable { mutableStateOf(-1L) }
    // 展开某个发行版后一键定位到它的下载区（跳过可能很长的说明正文）。
    val assetsAnchor = remember { mutableStateMapOf<Long, BringIntoViewRequester>() }
    var focusAssets by remember { mutableStateOf<Long?>(null) }
    val dlVer by Downloader.historyVersion.collectAsState()
    val dlRecords = remember(dlVer) {
        Downloader.history(ctx).filter { it.repo == cacheKey }
    }
    // “已下载”不能只看文件名：同一个仓库里不同发行版可以有同名附件，同一位置也可能被换成新文件。
    // 有资产 ID 的按 ID 精确比对；老记录退回“发行版 tag + 大小”，并确认本地文件还在。
    fun isDownloaded(a: Asset, tag: String?): Boolean = dlRecords.any { r ->
        if (r.name != a.name) return@any false
        val localOk = r.localPath?.let { java.io.File(it).exists() } ?: true
        if (!localOk) return@any false
        if (r.assetId != 0L) r.assetId == a.id
        else (r.release == null || r.release == tag) &&
            (r.size <= 0L || a.size <= 0L || r.size == a.size)
    }
    // 已经下到本机的附件才能取到真实图标：安装包直接读归档里的应用图标，
    // 图片/视频直接读封面。没下载过的附件不联网猜图标，保持原来的类型标签。
    val localAssets = remember(dlVer) {
        Downloader.history(ctx).filter { it.repo == cacheKey }
            .mapNotNull { r -> r.localPath?.let { p -> r.name to File(p) } }
            .toMap()
    }
    // 展开某一版会自动定位到它的附件区；想回顶部看最新一版的说明时，不用一路往上滑。
    val showBackTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset > 600 }
    }
    // 最近一次“展开定位”到的发行版条目索引：回顶部先回到这一版自己的开头，再点一次才回整页最顶。
    var anchorIndex by remember { mutableStateOf(0) }

    var showCreate by rememberSaveable { mutableStateOf(false) }
    var uploadTargetId by rememberSaveable { mutableStateOf(-1L) }
    var editTarget by remember { mutableStateOf<Release?>(null) }
    var delRelease by remember { mutableStateOf<Release?>(null) }
    var delAsset by remember { mutableStateOf<Triple<Long, String, Long>?>(null) }
    var assetUploading by remember { mutableStateOf(false) }
    var assetName by remember { mutableStateOf("") }
    var assetSent by remember { mutableStateOf(0L) }
    var assetTotal by remember { mutableStateOf(0L) }
    var assetPct by remember { mutableStateOf(0) }
    var assetBarVisible by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }

    suspend fun load(p: Int, replace: Boolean, silent: Boolean = false) {
        if (p == 1 && !silent) loading = true
        try {
            val pg = Api.releases(owner, name, p)
            list = if (replace) pg.items else list + pg.items
            if (replace) UiCache.repoReleases[cacheKey] = list
            hasNext = pg.hasNext; page = p; error = null
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) { if (!silent) error = e.message }
        loading = false
    }
    LaunchedEffect(Unit) {
        val cached = UiCache.repoReleases[cacheKey]
        if (cached != null && cached.isNotEmpty()) { list = cached; loading = false; load(1, true, silent = true) }
        else load(1, true)
    }
    // 从通知点进来：自动展开对应的发行版，直接看到附件/下载按钮
    LaunchedEffect(list) {
        val pid = UiCache.pendingRelease[cacheKey]
        val ptag = UiCache.pendingReleaseTag[cacheKey]
        if (pid != null && pid > 0) {
            if (list.any { it.id == pid }) { expanded = pid; UiCache.pendingRelease.remove(cacheKey) }
        } else if (!ptag.isNullOrBlank()) {
            val hit = list.firstOrNull { it.tag_name == ptag }
            if (hit != null) { expanded = hit.id; UiCache.pendingReleaseTag.remove(cacheKey) }
        }
    }

    // 发行版/APK 实时刷新：别人刚上传也能在几秒内出现
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(1_000L)
            if (page == 1 && !loading) runCatching { load(1, true, silent = true) }
        }
    }

    fun copy(text: String, tip: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(Res.t(R.string.csv_79d3abe929), text))
        Toast.makeText(ctx, tip, Toast.LENGTH_SHORT).show()
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uploadTargetId < 0) return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        val rel = list.firstOrNull { it.id == uploadTargetId } ?: return@rememberLauncherForActivityResult
        scope.launch {
            var f: File? = null
            try {
                assetUploading = true; assetBarVisible = true; assetName = ""; assetSent = 0L; assetTotal = 0L; assetPct = 0
                f = File.createTempFile("ghpro_asset_", ".tmp", ctx.cacheDir)
                var n = uri.lastPathSegment?.substringAfterLast('/') ?: "asset.bin"
                runCatching {
                    ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && c.moveToFirst()) c.getString(idx)?.takeIf { it.isNotBlank() }?.let { n = it }
                    }
                }
                assetName = n
                ctx.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
                assetTotal = f.length()
                snackbar.showSnackbar(Res.t(R.string.dyn_df978d330f, n))
                val ret = Api.uploadReleaseAsset(owner, name, rel.id, f, n) { sent, total ->
                    assetSent = sent; assetTotal = total
                    assetPct = if (total > 0) ((sent * 100) / total).toInt() else 0
                }
                val id = ret.get("id")?.asLong ?: 0L
                val url = ret.get("browser_download_url")?.asString ?: ""
                val sz = ret.get("size")?.asLong ?: f.length()
                f.delete()
                // 立刻把附件塞进当前列表，不用切页也能看到
                list = list.map { r ->
                    if (r.id == rel.id) r.copy(assets = (r.assets ?: emptyList()) + Asset(id = id, name = n, size = sz, download_count = 0, browser_download_url = url)) else r
                }
                expanded = rel.id
                snackbar.showSnackbar(Res.t(R.string.dyn_a7f8efe10b, n))
                load(1, true, silent = true)
            } catch (e: Exception) {
                snackbar.showSnackbar(Res.t(R.string.dyn_74cb342c92, e.message))
            } finally {
                f?.delete()
                assetUploading = false
                assetBarVisible = false
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                // GitHub 发行版接口不返回总数；还有下一页时显示 N+，不再一直显示已加载条数。
                Text(Res.t(R.string.dyn_98f5a3e1c5, if (hasNext) "${list.size}+" else list.size.toString()),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { showCreate = true }) {
                    Icon(Icons.Filled.Add, null, Modifier.size(16.dp)); Text(Res.t(R.string.csv_90dd876e1b), fontSize = 12.sp)
                }
            }
            if (assetUploading && assetBarVisible) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Res.t(R.string.release_uploading_asset, assetName.ifBlank { "…" }), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            LinearProgressIndicator(progress = { assetPct / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
                            Text(if (assetTotal > 0)
                                "$assetPct% · ${humanSize(assetSent)} / ${humanSize(assetTotal)}"
                            else Res.t(R.string.csv_3fceda21d4), fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { assetBarVisible = false; Toast.makeText(ctx, Res.t(R.string.csv_948677f437), Toast.LENGTH_SHORT).show() }) {
                            Text(Res.t(R.string.csv_dce5379cb9), fontSize = 11.sp)
                        }
                    }
                }
            }
            // 发行版也支持滑到底自动续拉。
            // 展开后一键定位到该发行版的下载区：等布局测量完再滚，正文再长也不用先手动滑。
            LaunchedEffect(focusAssets, expanded) {
                val id = focusAssets ?: return@LaunchedEffect
                if (expanded != id) return@LaunchedEffect
                withFrameNanos { }
                withFrameNanos { }
                // 先把这一版拉到条目顶部，再滚到附件区：两步都在同一坐标系里，不会因为正文高度变化而偏
                val idx = list.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    anchorIndex = idx
                    runCatching { listState.animateScrollToItem(idx) }
                    withFrameNanos { }
                    withFrameNanos { }
                }
                runCatching { assetsAnchor[id]?.bringIntoView() }
                focusAssets = null
            }
            // 从“正在朗读”通知点进来：自动展开并定位到正在读的那一版
            val targetRelease by Bus.targetRelease.collectAsState()
            LaunchedEffect(targetRelease, list.size) {
                val id = targetRelease
                if (id <= 0 || list.none { it.id == id }) return@LaunchedEffect
                expanded = id
                focusAssets = id
                Bus.targetRelease.value = -1L
            }
            LaunchedEffect(listState, list.size, hasNext) {
                snapshotFlow { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
                    .collect { last ->
                        if (hasNext && !loadingMore && last >= list.size - 3) {
                            loadingMore = true
                            try { load(page + 1, false) } finally { loadingMore = false }
                        }
                    }
            }
            when {
                loading && list.isEmpty() -> LoadingBox()
                error != null && list.isEmpty() -> ErrorBox(error) { scope.launch { load(1, true) } }
                list.isEmpty() -> EmptyBox(Res.t(R.string.csv_fae576d3df))
                else -> LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    // 正在朗读时列表最上方一条：看得见在读哪一版，也能直接停；不会盖住上面的标题行
                    if (Reader.speaking) item(key = "reading-banner") {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.secondaryContainer)
                                .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.VolumeUp, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "${Res.t(R.string.rel_reading)} ${Reader.nowTitle.orEmpty()}",
                                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = { Reader.stop() },
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) { Text(Res.t(R.string.rel_read_stop), fontSize = 11.sp) }
                        }
                    }
                    items(list, key = { it.id }) { rel ->
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable {
                                    if (expanded == rel.id) {
                                        expanded = -1L
                                    } else {
                                        expanded = rel.id
                                        // 展开就直奔下载区：说明再长也不用先滑一大段
                                        focusAssets = rel.id
                                    }
                                }) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(rel.name?.takeIf { it.isNotBlank() } ?: rel.tag_name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        if (rel.prerelease) { Spacer(Modifier.width(5.dp)); TinyTag(Res.t(R.string.csv_1429c6f95b), GH.purple) }
                                        if (rel.draft) { Spacer(Modifier.width(5.dp)); TinyTag(Res.t(R.string.csv_22b4334f91), GH.yellow) }
                                    }
                                    Spacer(Modifier.height(3.dp))
                                    Text(Res.t(R.string.release_meta, rel.tag_name, timeAgo(rel.published_at ?: rel.created_at), rel.assets?.size ?: 0, rel.author?.login ?: ""),
                                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton({ copy(rel.html_url ?: "", Res.t(R.string.csv_3095ed574c)) }) {
                                    Icon(Icons.Filled.ContentCopy, Res.t(R.string.csv_879058ce06), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                IconButton({
                                    val u = rel.html_url ?: githubUrl(cacheKey, "/releases/tag/${rel.tag_name}")
                                    shareUrl(ctx, "${rel.name ?: rel.tag_name} · $cacheKey", u)
                                }) {
                                    Icon(Icons.Filled.Share, Res.t(R.string.wv_share), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(if (expanded == rel.id) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                            }
                            if (expanded == rel.id) {
                                val anchor = remember(rel.id) { BringIntoViewRequester() }
                                SideEffect { assetsAnchor[rel.id] = anchor }
                                if (!rel.body.isNullOrBlank()) {
                                    // 朗读这一版说明：代码块/网址/图片/表格线/表情短码都不读，可随时停止，
                                    // 退出页面也可以继续听（朗读在系统语音引擎里跑）。
                                    TextButton(
                                        onClick = { Reader.toggle(ctx, rel.body, "${rel.tag_name} · $cacheKey", rel.id, cacheKey) },
                                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                                    ) {
                                        Icon(
                                            if (Reader.speaking && Reader.nowId == rel.id) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                                            null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.primary
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            if (Reader.speaking && Reader.nowId == rel.id) Res.t(R.string.rel_read_stop) else Res.t(R.string.rel_read),
                                            fontSize = 11.sp, color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(Modifier.height(2.dp))
                                    // 发行版说明也需要翻译；用紧凑控件，翻译/目标语言不挤占正文排版。
                                    val itemIndex = list.indexOfFirst { it.id == rel.id }.coerceAtLeast(0)
                                    TranslateBlock(
                                        text = rel.body!!.take(20_000),
                                        style = TextStyle(fontSize = 12.sp, lineHeight = 18.sp),
                                        auto = Cfg.translateAuto,
                                        compact = true,
                                        onTranslated = {
                                            // 翻译改变正文高度时 LazyColumn 的像素锚点会漂移；
                                            // 翻完把这条发行版顶部拉回来，用户不用再向上找译文。
                                            scope.launch { runCatching { listState.animateScrollToItem(itemIndex) } }
                                        }
                                    )
                                } else {
                                    Spacer(Modifier.height(6.dp))
                                    Text(Res.t(R.string.csv_04e7ab009a), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.height(8.dp))
                                // 下载进度统一只显示在仓库头部 ActiveDownloadStrip。
                                // 这里不再复制一份进度/打开/取消，避免下方列表被撑高、页面来回跳动。
                                Column(Modifier.bringIntoViewRequester(anchor)) {
                                rel.assets?.forEach { a ->
                                    val ext = assetExt(a.name)
                                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                        // 文件名完整换行显示，不再为了给右侧按钮留位置而省略。
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                            val localAsset = localAssets[a.name]
                                            if (localAsset != null && FileThumb.hasThumb(localAsset.name)) {
                                                FileThumbIcon(localAsset, 26.dp, 6.dp,
                                                    Modifier.padding(top = 1.dp))
                                                Spacer(Modifier.width(6.dp))
                                            } else if (ext != null) {
                                                AssetTypeTag(a.name)
                                                Spacer(Modifier.width(6.dp))
                                            }
                                            Text(a.name.ifBlank { Res.t(R.string.csv_df5cbefc84) }, fontSize = 12.sp, lineHeight = 16.sp,
                                                modifier = Modifier.weight(1f))
                                        }
                                        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                            Text(Res.t(R.string.dyn_6ff9b4326a, humanSize(a.size), a.download_count),
                                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                            if (isDownloaded(a, rel.tag_name)) {
                                                TinyTag(Res.t(R.string.csv_9719fec8fe), GH.green)
                                                Spacer(Modifier.width(2.dp))
                                            }
                                            IconButton({ copy(a.browser_download_url ?: "", Res.t(R.string.csv_c6c1f1ff15)) }) {
                                                Icon(Icons.Filled.ContentCopy, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            IconButton({
                                                val u = a.browser_download_url ?: return@IconButton
                                                shareUrl(ctx, a.name, u)
                                            }) {
                                                Icon(Icons.Filled.Share, Res.t(R.string.wv_share), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            IconButton(onClick = {
                                                val url = a.browser_download_url ?: return@IconButton
                                                Toast.makeText(ctx, Res.t(R.string.dyn_99021a48c0, a.name), Toast.LENGTH_SHORT).show()
                                                Downloader.startDownload(ctx, url, a.name, token = Cfg.token, source = Res.t(R.string.csv_952b99cf2e),
                                                    repo = "$owner/$name", release = rel.tag_name,
                                                    expectedSize = a.size, assetId = a.id,
                                                    onDone = { /* 完成提示统一由白色系统通知 + 行内 100% 展示，不再弹黑色 Toast */ }, 
                                                    onError = { m ->
                                                        Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show()
                                                    })
                                            }) { Icon(Icons.Filled.Download, null, Modifier.size(18.dp), tint = GH.blue) }
                                            if (repo.permissions?.push == true) {
                                                IconButton(onClick = {
                                                    delAsset = Triple(a.id, a.name, rel.id)
                                                }) { Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red) }
                                            }
                                        }
                                    }
                                    Divider1()
                                }
                                Spacer(Modifier.height(6.dp))
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(enabled = !assetUploading, onClick = { uploadTargetId = rel.id; picker.launch("*/*") }) {
                                        Icon(Icons.Filled.Upload, null, Modifier.size(15.dp)); Text(Res.t(R.string.csv_0063c51e22), fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = { copy(rel.html_url ?: "", Res.t(R.string.csv_3095ed574c)) }) {
                                        Icon(Icons.Filled.ContentCopy, null, Modifier.size(15.dp)); Text(Res.t(R.string.csv_879058ce06), fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = {
                                        val u = rel.html_url ?: githubUrl(cacheKey, "/releases/tag/${rel.tag_name}")
                                        shareUrl(ctx, "${rel.name ?: rel.tag_name} · $cacheKey", u)
                                    }) {
                                        Icon(Icons.Filled.Share, null, Modifier.size(15.dp)); Text(Res.t(R.string.wv_share), fontSize = 11.sp)
                                    }
                                    OutlinedButton(onClick = { openExternalBrowser(ctx, rel.html_url) }) { Text(Res.t(R.string.csv_912302cb02), fontSize = 11.sp) }
                                    if (repo.permissions?.push == true) {
                                        OutlinedButton(onClick = { editTarget = rel }) { Text(Res.t(R.string.csv_a5354f9c6c), fontSize = 11.sp) }
                                        OutlinedButton(onClick = { delRelease = rel }) { Text(Res.t(R.string.csv_64907b4688), fontSize = 11.sp, color = GH.red) }
                                    }
                                }
                                }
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
        if (showBackTop) {
            SmallFab(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 72.dp)) {
                scope.launch {
                    val first = listState.firstVisibleItemIndex
                    val off = listState.firstVisibleItemScrollOffset
                    // 两级：在某一版内部（或已经滚过它）→ 先回这一版的顶部；已经在那一版顶部 → 再回整页最顶
                    val target = if (anchorIndex > 0 && (first > anchorIndex || (first == anchorIndex && off > 0))) anchorIndex else 0
                    listState.animateScrollToItem(target)
                    if (target == 0) anchorIndex = 0
                }
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter))
    }

    if (showCreate) {
        var tag by rememberSaveable { mutableStateOf("") }
        var rname by rememberSaveable { mutableStateOf("") }
        var body by rememberSaveable { mutableStateOf("") }
        var draft by rememberSaveable { mutableStateOf(false) }
        var pre by rememberSaveable { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) showCreate = false },
            title = { Text(Res.t(R.string.csv_90dd876e1b)) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(tag, { tag = it }, label = { Text(Res.t(R.string.csv_8e293d430c)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(rname, { rname = it }, label = { Text(Res.t(R.string.csv_32c65d8d74)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(body, { body = it }, label = { Text(Res.t(R.string.csv_c5acebf21e)) }, minLines = 4)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(draft, { draft = it }); Text(Res.t(R.string.csv_22b4334f91), fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Checkbox(pre, { pre = it }); Text(Res.t(R.string.csv_1429c6f95b), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = tag.isNotBlank() && !busy, onClick = {
                    scope.launch {
                        busy = true
                        try {
                            val created = Api.createRelease(owner, name, tag, rname, body, draft, pre, repo.default_branch)
                            Cfg.touchRepo(repo.full_name)
                            // 立刻插入列表并展开，不用切页
                            list = listOf(created) + list.filter { it.id != created.id }
                            expanded = created.id
                            showCreate = false
                            Toast.makeText(ctx, Res.t(R.string.dyn_6068892c88, created.tag_name), Toast.LENGTH_SHORT).show()
                            Bus.poke()
                            load(1, true, silent = true)
                        } catch (e: Exception) {
                            snackbar.showSnackbar(Res.t(R.string.dyn_d832132e6d, e.message))
                        } finally { busy = false }
                    }
                }) { Text(if (busy) Res.t(R.string.csv_d156b373ad) else Res.t(R.string.csv_d9ac9228e8)) }
            },
            dismissButton = { TextButton({ if (!busy) showCreate = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    editTarget?.let { rel ->
        var ename by remember(rel.id) { mutableStateOf(rel.name ?: rel.tag_name) }
        var ebody by remember(rel.id) { mutableStateOf(rel.body ?: "") }
        var edraft by remember(rel.id) { mutableStateOf(rel.draft) }
        var epre by remember(rel.id) { mutableStateOf(rel.prerelease) }
        var ebusy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!ebusy) editTarget = null },
            title = { Text(Res.t(R.string.csv_a5354f9c6c), fontSize = 15.sp) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(ename, { ename = it }, label = { Text(Res.t(R.string.csv_32c65d8d74)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(ebody, { ebody = it }, label = { Text(Res.t(R.string.csv_fa6362d9b2)) }, minLines = 5)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(edraft, { edraft = it }); Text(Res.t(R.string.csv_22b4334f91), fontSize = 12.sp)
                        Spacer(Modifier.width(8.dp))
                        Checkbox(epre, { epre = it }); Text(Res.t(R.string.csv_1429c6f95b), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = !ebusy, onClick = {
                    ebusy = true
                    scope.launch {
                        try {
                            val updated = Api.patchRelease(owner, name, rel.id, mapOf(
                                "name" to ename, "body" to ebody, "draft" to edraft, "prerelease" to epre
                            ))
                            list = list.map { if (it.id == rel.id) updated else it }
                            UiCache.repoReleases[cacheKey] = list
                            editTarget = null
                            Toast.makeText(ctx, Res.t(R.string.csv_70b516446c), Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_a1820dd95c, e.message)) }
                        finally { ebusy = false }
                    }
                }) { Text(if (ebusy) Res.t(R.string.csv_9b5d32d18c) else Res.t(R.string.csv_be5fbbe34c)) }
            },
            dismissButton = { TextButton({ if (!ebusy) editTarget = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    delAsset?.let { (assetId, assetName, relId) ->
        AlertDialog(
            onDismissRequest = { delAsset = null },
            title = { Text(Res.t(R.string.del_asset_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.del_asset_body, assetName), fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            Api.deleteAsset(owner, name, assetId)
                            list = list.map { r -> if (r.id == relId) r.copy(assets = r.assets?.filter { it.id != assetId }) else r }
                            snackbar.showSnackbar(Res.t(R.string.csv_bb48d7f6bd))
                            load(1, true, silent = true)
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                        delAsset = null
                    }
                }) { Text(Res.t(R.string.action_confirm)) }
            },
            dismissButton = { TextButton({ delAsset = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    delRelease?.let { rel ->
        AlertDialog(
            onDismissRequest = { delRelease = null },
            title = { Text(Res.t(R.string.del_release_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.del_release_body, rel.tag_name), fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        try {
                            Api.deleteRelease(owner, name, rel.id)
                            list = list.filter { it.id != rel.id }
                            snackbar.showSnackbar(Res.t(R.string.csv_bdb17e1e40))
                            load(1, true, silent = true)
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_b0ef7f238c, e.message)) }
                        delRelease = null
                    }
                }) { Text(Res.t(R.string.action_confirm)) }
            },
            dismissButton = { TextButton({ delRelease = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

}
