package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.DirListing
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.download.Downloader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException

@Composable
fun CodeTab(nav: NavController, owner: String, name: String, repo: Repo) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var branch by remember { mutableStateOf(repo.default_branch ?: "main") }
    var branches by remember { mutableStateOf(listOf<String>()) }
    var branchMenu by remember { mutableStateOf(false) }
    var path by remember { mutableStateOf(UiCache.codePath["$owner/$name"] ?: "") }
    var listing by remember { mutableStateOf(UiCache.codeListing["$owner/$name|${repo.default_branch ?: "main"}|${UiCache.codePath["$owner/$name"] ?: ""}"]) }
    var loading by remember { mutableStateOf(listing == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var scrollReady by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    fun codeScrollKey() = "$owner/$name|$branch|$path"
    fun saveCodeScroll() {
        UiCache.codeScroll[codeScrollKey()] = listState.firstVisibleItemIndex
        UiCache.codeScrollOffset[codeScrollKey()] = listState.firstVisibleItemScrollOffset
    }
    var pendingUpload by remember { mutableStateOf<Uri?>(null) }
    var uploadTarget by remember { mutableStateOf("") }
    var overwriteConfirm by remember { mutableStateOf(false) }
    var pendingOverwriteUri by remember { mutableStateOf<Uri?>(null) }
    var pendingOverwriteTarget by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var uploadPercent by remember { mutableStateOf(0) }
    var uploadSent by remember { mutableStateOf(0L) }
    var uploadTotalBytes by remember { mutableStateOf(0L) }
    var uploadFileBytes by remember { mutableStateOf(0L) }
    var showUploadBar by remember { mutableStateOf(true) }
    var selecting by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
    var confirmBulk by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val deleteKey = "$owner/$name|$branch"
    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            var name = "file.bin"
            runCatching {
                ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && c.moveToFirst()) name = c.getString(idx) ?: name
                }
            }
            uploadTarget = (if (path.isBlank()) name else "$path/$name")
            pendingUpload = uri
        }
    }

    suspend fun load(silent: Boolean = false) {
        // 删除提交进行中：自动刷新先停，避免旧目录把刚删掉的文件又“闪现”回来
        if (deleteKey in UiCache.deletingCode) { loading = false; return }
        if (!silent) loading = true
        error = null
        try {
            listing = Api.contents(owner, name, path, branch)
            listing?.let { UiCache.codeListing["$owner/$name|$branch|$path"] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) {
            val api = e as? com.luogen.ghpro.data.ApiException
            if (!silent) {
                when (api?.code) {
                    403 -> error = Res.t(R.string.err_forbidden)
                    409 -> { listing = DirListing(false, emptyList(), null); error = null }
                    404 -> {
                        val body = api.body.orEmpty()
                        val looksEmpty = body.contains("empty", true) || body.contains("No commit found", true)
                        if (looksEmpty) {
                            // GitHub 空仓库的 contents 接口返回 404 + “This repository is empty.”，这不是权限错误。
                            listing = DirListing(false, emptyList(), null)
                            error = null
                        } else {
                            // 分支名可能不是 main/dev：用仓库真实默认分支再试一次，避免把“分支不存在”误报成无权限。
                            val info = runCatching { Api.repo(owner, name) }.getOrNull()
                            val realBranch = info?.default_branch?.takeIf { it.isNotBlank() }
                            if (realBranch != null && realBranch != branch) {
                                branch = realBranch; error = null; loading = false; return
                            }
                            // 仓库能读到但 commits 为空（GitHub 对空仓库返回 409）就显示空目录，不弹红字。
                            val commits = runCatching { Api.commits(owner, name, realBranch ?: branch, 1) }
                            val commitError = commits.exceptionOrNull()?.message.orEmpty()
                            val emptyRepo = (commits.isSuccess && commits.getOrNull()?.items.isNullOrEmpty()) ||
                                commitError.contains("409") || commitError.contains("empty", true)
                            if (emptyRepo) {
                                listing = DirListing(false, emptyList(), null)
                                error = null
                            } else if (info != null) {
                                error = Res.t(R.string.err_not_found)
                            } else {
                                error = Res.t(R.string.err_forbidden)
                            }
                        }
                    }
                    else -> error = e.message ?: Res.t(R.string.csv_be8da5c620)
                }
            }
        }
        loading = false
    }

    androidx.activity.compose.BackHandler(enabled = selecting || path.isNotEmpty()) {
        if (selecting) { selecting = false; selected.clear() }
        else { saveCodeScroll(); path = path.substringBeforeLast('/', "") }
    }
    LaunchedEffect(branch, path) {
        UiCache.codePath["$owner/$name"] = path
        scrollReady = false
        val key = codeScrollKey()
        val idx = UiCache.codeScroll[key] ?: 0
        val off = UiCache.codeScrollOffset[key] ?: 0
        // 先恢复一次（列表已有缓存时立刻生效）；网络刷新完再恢复一次（首次进入文件夹时生效）。
        if (idx > 0 || off > 0) runCatching { listState.scrollToItem(idx, off) }
        val cached = UiCache.codeListing["$owner/$name|$branch|$path"]
        if (cached != null) {
            listing = cached; loading = false
            scrollReady = true
            load(silent = true)
        } else {
            load()
            if (idx > 0 || off > 0) runCatching { listState.scrollToItem(idx, off) }
            scrollReady = true
        }
    }
    // 记住每个目录的滚动位置：点文件/文件夹再返回，回到原来那一行，不从顶部重来。
    LaunchedEffect(branch, path, listState) {
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { (i, o) ->
                if (!scrollReady) return@collect
                val key = codeScrollKey()
                UiCache.codeScroll[key] = i
                UiCache.codeScrollOffset[key] = o
            }
    }
    // 代码页实时刷新：别人新建/删除/修改文件，约 1.5 秒内自动出现；
    // 静默刷新，不闪 loading、不重置滚动位置。
    LaunchedEffect(branch, path) {
        while (isActive) {
            delay(1_000L)
            if (!selecting && !uploading && !deleting && deleteKey !in UiCache.deletingCode) runCatching { load(silent = true) }
        }
    }
    LaunchedEffect(Unit) {
        branches = runCatching { Api.branches(owner, name).map { it.name } }.getOrDefault(emptyList())
            .ifEmpty { listOf(repo.default_branch ?: "main") }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box {
                TextButton(onClick = { branchMenu = true }) {
                    Text(branch, fontSize = 12.sp, maxLines = 1)
                    Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(16.dp))
                }
                DropdownMenu(branchMenu, { branchMenu = false }) {
                    branches.forEach { b ->
                        DropdownMenuItem(text = { Text(b, fontSize = 12.sp) }, onClick = { branch = b; path = ""; branchMenu = false })
                    }
                }
            }
            Text("/" + path.ifBlank { "" }, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (path.isNotEmpty()) {
                TextButton(onClick = { path = path.substringBeforeLast('/', "") }) { Text(Res.t(R.string.csv_6336b4de88), fontSize = 11.sp) }
            }
            IconButton({ selecting = !selecting; selected.clear() }) {
                Icon(Icons.Filled.CheckCircle, Res.t(R.string.csv_443f46c76e), tint = if (selecting) GH.blue else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            IconButton({ uploadPicker.launch("*/*") }, enabled = !uploading) {
                Icon(Icons.Filled.Upload, Res.t(R.string.csv_a6fc9e3ae6), tint = GH.blue)
            }
            IconButton(onClick = {
                nav.navigate("file?owner=$owner&repo=$name&branch=${Uri.encode(branch)}&path=${Uri.encode(if (path.isBlank()) "" else "$path/")}&isNew=1")
            }) { Icon(Icons.Filled.Add, Res.t(R.string.csv_e48a715738), tint = GH.green) }
        }

        if (uploading && showUploadBar) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Res.t(R.string.dyn_df978d330f, uploadTarget.ifBlank { Res.t(R.string.csv_a6fc9e3ae6) }), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        LinearProgressIndicator(progress = { uploadPercent / 100f }, modifier = Modifier.fillMaxWidth().padding(top = 3.dp))
                        Text(if (uploadTotalBytes > 0)
                            Res.t(R.string.dyn_0a66932a31, uploadPercent, humanSize(uploadSent), humanSize(uploadTotalBytes))
                        else Res.t(R.string.dyn_21360863e7, humanSize(uploadFileBytes)),
                            fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp))
                    }
                    TextButton(onClick = { showUploadBar = false; Toast.makeText(ctx, Res.t(R.string.csv_948677f437), Toast.LENGTH_SHORT).show() }) {
                        Text(Res.t(R.string.csv_dce5379cb9), fontSize = 11.sp)
                    }
                }
            }
        }

        if (deleting) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(Res.t(R.string.csv_5a83aca874), fontSize = 11.sp, color = GH.red)
            }
        }

        if (selecting) {
            val all = listing?.items ?: emptyList()
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant).padding(horizontal = 10.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(Res.t(R.string.dyn_71955de102, selected.size), fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    if (selected.size == all.size) selected.clear() else { selected.clear(); selected.addAll(all.map { it.path }) }
                }) { Text(if (selected.size == all.size) Res.t(R.string.csv_a04144e4d7) else Res.t(R.string.csv_66eeacd93a), fontSize = 11.sp) }
                TextButton(enabled = selected.isNotEmpty(), onClick = { confirmBulk = true }) {
                    Icon(Icons.Filled.Delete, null, Modifier.size(15.dp), tint = GH.red)
                    Text(Res.t(R.string.csv_2f4aaddde3), fontSize = 11.sp, color = GH.red)
                }
                TextButton({ selecting = false; selected.clear() }) { Text(Res.t(R.string.csv_c3992269b4), fontSize = 11.sp) }
            }
        }
        when {
            loading -> LoadingBox()
            error != null -> ErrorBox(error) { scope.launch { load() } }
            else -> {
                val l = listing
                if (l == null || l.items.isEmpty()) EmptyBox(Res.t(R.string.csv_a21f6ab17d))
                else LazyColumn(Modifier.fillMaxSize(), state = listState) {
                    items(l.items.sortedWith(compareBy({ it.type != "dir" }, { it.name })), key = { it.sha + it.path }) { item ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                if (selecting) {
                                    if (selected.contains(item.path)) selected.remove(item.path) else selected.add(item.path)
                                } else if (item.type == "dir") { saveCodeScroll(); path = item.path }
                                else { saveCodeScroll(); nav.navigate("file?owner=$owner&repo=$name&branch=${Uri.encode(branch)}&path=${Uri.encode(item.path)}&isNew=0") }
                            }.padding(horizontal = 10.dp, vertical = if (selecting) 6.dp else 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selecting) {
                                Checkbox(checked = selected.contains(item.path), onCheckedChange = { checked ->
                                    if (checked) selected.add(item.path) else selected.remove(item.path)
                                }, modifier = Modifier.size(24.dp))
                                Spacer(Modifier.width(6.dp))
                            }
                            RepoFileIcon(
                                isDir = item.type == "dir",
                                path = item.path,
                                fileName = item.name,
                                size = item.size,
                                owner = owner,
                                repo = name,
                                branch = branch
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(item.name, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (item.type != "dir") Text(humanSize(item.size), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Divider1()
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                Toast.makeText(ctx, Res.t(R.string.csv_be72b70f20), Toast.LENGTH_SHORT).show()
                                Downloader.startDownload(ctx, "https://github.com/$owner/$name/archive/refs/heads/$branch.zip",
                                    "$name-$branch.zip", token = Cfg.token, source = Res.t(R.string.csv_47415cb736), repo = "$owner/$name",
                                    onDone = { },
                                    onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                            }) { Icon(Icons.Filled.Download, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(Res.t(R.string.csv_6ec82eca9a), fontSize = 12.sp) }
                        }
                    }
                }
            }
        }
    }

    fun runUpload(target: String, uri: Uri) {
        pendingUpload = null
        showUploadBar = true
        Bus.actions.launch {
            uploading = true
            showUploadBar = true
            uploadPercent = 0; uploadSent = 0L; uploadTotalBytes = 0L; uploadFileBytes = 0L
            var tmp: java.io.File? = null
            try {
                tmp = java.io.File.createTempFile("ghpro_upload_", ".bin", ctx.cacheDir)
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openInputStream(uri)?.use { input -> tmp.outputStream().use { input.copyTo(it) } }
                        ?: throw java.io.IOException(Res.t(R.string.csv_8ab71945be))
                }
                val size = tmp.length()
                uploadFileBytes = size
                if (size > 2L * 1024 * 1024 * 1024) throw java.io.IOException(Res.t(R.string.csv_6f70349c16))
                if (size > 30L * 1024 * 1024) {
                    Toast.makeText(ctx, Res.t(R.string.dyn_314ae1457a, size / 1024 / 1024), Toast.LENGTH_LONG).show()
                    val oid = Api.lfsUpload(owner, name, tmp) { sent, total ->
                        uploadSent = sent; uploadTotalBytes = total
                        uploadPercent = if (total > 0) ((sent * 100) / total).toInt() else 0
                    }
                    Api.lfsCommit(owner, name, target, branch, oid, size, "upload ${target.substringAfterLast('/')} via LFS")
                } else {
                    val bytes = withContext(Dispatchers.IO) { tmp.readBytes() }
                    val sha = runCatching { Api.fileItem(owner, name, target, branch).sha }.getOrNull()
                    Api.putFile(owner, name, target, "upload ${target.substringAfterLast('/')}",
                        android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP), sha, branch) { sent, total ->
                        uploadSent = sent; uploadTotalBytes = total
                        uploadPercent = if (total > 0) ((sent * 100) / total).toInt() else 0
                    }
                }
                tmp?.delete()
                UiCache.codeListing.keys.filter { it.startsWith("$owner/$name|") }.forEach { UiCache.codeListing.remove(it) }
                UiCache.fileContent.remove("$owner/$name|$branch|$target")
                Cfg.touchRepo("$owner/$name")
                uploadPercent = 100
                showUploadBar = false
                Toast.makeText(ctx, Res.t(R.string.dyn_45d7453da3, target), Toast.LENGTH_LONG).show()
                uploadTarget = ""
                load(true)
            } catch (e: Exception) {
                tmp?.delete()
                Toast.makeText(ctx, Res.t(R.string.dyn_74cb342c92, e.message), Toast.LENGTH_LONG).show()
            }
            uploading = false
            showUploadBar = false
            uploadSent = 0L; uploadTotalBytes = 0L; uploadPercent = 0
        }
    }

    val pu = pendingUpload
    if (pu != null) {
        AlertDialog(
            onDismissRequest = { if (!uploading) pendingUpload = null },
            title = { Text(Res.t(R.string.csv_a6fc9e3ae6), fontSize = 15.sp) },
            text = {
                Column {
                    Text(Res.t(R.string.dyn_b324535d9e, branch), fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(uploadTarget, { uploadTarget = it }, label = { Text(Res.t(R.string.csv_fe23c46a52)) },
                        singleLine = true, modifier = Modifier.fillMaxWidth())
                }
            },
            confirmButton = {
                TextButton(enabled = uploadTarget.isNotBlank() && !uploading, onClick = {
                    val target = uploadTarget.trim().trim('/')
                    if (target.isBlank()) return@TextButton
                    if (!validUploadPath(target)) { android.widget.Toast.makeText(ctx, Res.t(R.string.err_bad_upload_path), android.widget.Toast.LENGTH_LONG).show(); return@TextButton }
                    val chosen = pu ?: return@TextButton
                    // 点了上传就立刻关弹窗、立刻出进度条；查重放到后台做，
                    // 不然要等一个网络请求回来弹窗才消失，手感像是“点了没反应”。
                    pendingUpload = null
                    uploadTarget = target
                    uploadFileBytes = 0L; uploadSent = 0L; uploadTotalBytes = 0L; uploadPercent = 0
                    showUploadBar = true
                    scope.launch {
                        val existingSha = runCatching { Api.fileItem(owner, name, target, branch).sha }.getOrNull()
                        if (existingSha != null) {
                            showUploadBar = false
                            pendingOverwriteUri = chosen; pendingOverwriteTarget = target; overwriteConfirm = true
                        } else runUpload(target, chosen)
                    }
                }) { Text(if (uploading) Res.t(R.string.dyn_04aa431382, uploadPercent) else Res.t(R.string.csv_d5a73b0c7f), fontSize = 13.sp) }
            },
            dismissButton = { TextButton({ if (!uploading) pendingUpload = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    if (overwriteConfirm) {
        AlertDialog(
            onDismissRequest = { overwriteConfirm = false; pendingOverwriteUri = null; pendingOverwriteTarget = "" },
            title = { Text(Res.t(R.string.overwrite_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.overwrite_body, pendingOverwriteTarget), fontSize = 13.sp) },
            confirmButton = {
                TextButton(onClick = {
                    val t = pendingOverwriteTarget
                    val u = pendingOverwriteUri
                    overwriteConfirm = false; pendingOverwriteUri = null; pendingOverwriteTarget = ""
                    if (u != null && t.isNotBlank()) runUpload(t, u)
                }) { Text(Res.t(R.string.action_confirm)) }
            },
            dismissButton = {
                TextButton({ overwriteConfirm = false; pendingOverwriteUri = null; pendingOverwriteTarget = "" }) {
                    Text(Res.t(R.string.csv_625fb26b4b))
                }
            }
        )
    }

    if (confirmBulk) {
        val targets = listing?.items?.filter { selected.contains(it.path) } ?: emptyList()
        AlertDialog(
            onDismissRequest = { confirmBulk = false },
            title = { Text(Res.t(R.string.dyn_2b4670da10, targets.size), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.csv_4fb272e451), fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmBulk = false
                    val snapshot = listing
                    val paths = targets.map { it.path }
                    if (paths.isEmpty()) return@TextButton
                    deleting = true
                    UiCache.deletingCode.add(deleteKey)
                    // 不再先假装删掉：列表保持原样并显示“正在删除”，GitHub 真实提交成功后才消失；
                    // 失败就原地不动，避免用户看到“空目录又回滚”的假象。
                    selecting = false
                    selected.clear()
                    Bus.actions.launch {
                        try {
                            val deleted = Api.deletePaths(owner, name, paths, branch)
                            if (deleted <= 0) throw java.io.IOException(Res.t(R.string.csv_5e11b7399e))
                            Cfg.touchRepo("$owner/$name")
                            UiCache.codeListing.keys.filter { it.startsWith("$owner/$name|") }.forEach { UiCache.codeListing.remove(it) }
                            listing = snapshot?.copy(items = snapshot.items.filter { it.path !in paths })
                            deleting = false
                            Toast.makeText(ctx, Res.t(R.string.dyn_2705f70826, deleted), Toast.LENGTH_LONG).show()
                            // 服务器提交成功，再静默拉一次校准；失败也不会把文件“变回来”。
                            runCatching { load(silent = true) }
                        } catch (e: Exception) {
                            listing = snapshot
                            deleting = false
                            Toast.makeText(ctx, Res.t(R.string.dyn_7fca1a25ff, e.message), Toast.LENGTH_LONG).show()
                        } finally {
                            UiCache.deletingCode.remove(deleteKey)
                        }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmBulk = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

}

private data class LfsRef(val oid: String, val size: Long)

private fun parseLfsPointer(text: String): LfsRef? {
    if (!text.startsWith("version https://git-lfs.github.com/spec/v1")) return null
    val oid = Regex("(?m)^oid sha256:([0-9a-f]{64})$").find(text)?.groupValues?.getOrNull(1) ?: return null
    val size = Regex("(?m)^size (\\d+)$").find(text)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
    return LfsRef(oid, size)
}

private fun looksBinary(bytes: ByteArray): Boolean {
    val n = minOf(bytes.size, 4096)
    if (n == 0) return false
    var bad = 0
    for (i in 0 until n) {
        val b = bytes[i].toInt() and 0xFF
        if (b == 0 || (b < 9) || (b in 14..31)) bad++
    }
    return bad * 100 > n * 5
}

private fun safePreview(text: String, limit: Int): String {
    if (text.length <= limit) return text
    var end = limit
    // 不在 UTF-16 代理对中间切断，避免把 emoji 截成乱码
    if (end > 0 && Character.isHighSurrogate(text[end - 1])) end -= 1
    return text.substring(0, end)
}

/** 误塞进文件路由的外部链接：协议冒号可能在解码后丢失（https:// 变成 https/），按 http/https 前缀识别。 */
private fun looksLikeExternalFilePath(p: String): Boolean {
    val x = p.trim()
    if (x.startsWith("http://") || x.startsWith("https://")) return true
    val first = x.substringBefore('/').lowercase()
    return first == "http" || first == "https"
}

/** 把解码后丢了协议冒号的路径还原成完整外链，交给 WebView。 */
private fun normalizeExternalPath(p: String): String {
    val x = p.trim()
    if (x.startsWith("http://") || x.startsWith("https://")) return x
    if (x.startsWith("https/")) return "https://" + x.removePrefix("https/")
    if (x.startsWith("http/")) return "http://" + x.removePrefix("http/")
    return x
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileScreen(nav: NavController, owner: String, name: String, branch: String, path: String, isNew: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    // 兜底：外部站点链接被误当成文件路径时，不渲染 404 错误页，
    // 直接交内置 WebView 打开并返回上一页，避免“文件不存在”错配。
    // 路由解码后协议冒号可能丢失（https:// 变成 https/），所以同时按 http/https 前缀识别。
    LaunchedEffect(path) {
        if (looksLikeExternalFilePath(path)) {
            openUrl(ctx, normalizeExternalPath(path))
            runCatching { nav.popBackStackSafe() }
        }
    }
    val fileKey = "$owner/$name|$branch|$path"
    var content by remember { mutableStateOf(UiCache.fileContent[fileKey] ?: "") }
    var original by remember { mutableStateOf(UiCache.fileContent[fileKey] ?: "") }
    var sha by remember { mutableStateOf<String?>(null) }
    var fileName by remember { mutableStateOf(path) }
    var editing by remember { mutableStateOf(isNew) }
    var loading by remember { mutableStateOf(!isNew && UiCache.fileContent[fileKey] == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var fatal404 by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    var deletingFile by remember { mutableStateOf(false) }
    var isFile by remember { mutableStateOf(true) }
    var lfsRef by remember { mutableStateOf<LfsRef?>(null) }
    var knownSize by remember { mutableStateOf(0L) }
    var previewKind by remember { mutableStateOf("text") }
    var imageUrl by remember { mutableStateOf<String?>(null) }
    // 图片不再直接交给 Coil 去请求远端（raw 域名在部分网络下极慢，页面会长时间空白）：
    // 先经 GhImage 按「api → 镜像 → 原始」抓成本地文件，抓到后再显示，中间给明确进度。
    var imgFile by remember { mutableStateOf<java.io.File?>(null) }
    var imgFetching by remember { mutableStateOf(false) }
    var imgFailed by remember { mutableStateOf(false) }
    var imgNonce by remember { mutableStateOf(0) }
    var fontFamily by remember { mutableStateOf<FontFamily?>(null) }
    val snackbar = remember { SnackbarHostState() }
    // 文件内搜索：只搜当前文件的内容，精确子串匹配；查看/编辑共用同一份命中列表。
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchIndex by remember { mutableStateOf(0) }
    var editorValue by remember { mutableStateOf(TextFieldValue(content)) }
    var codeWrap by remember { mutableStateOf(Cfg.codeWrap) }
    val wrapState = rememberLazyListState()
    val searchFocus = remember { FocusRequester() }
    val editorFocus = remember { FocusRequester() }
    val codeScroll = rememberScrollState()
    val codeHScroll = rememberScrollState()
    val density = LocalDensity.current
    val lineHeightPx = with(density) { 17.sp.toPx() }
    val previewLineCount = remember(content) {
        safePreview(content.replace("\r\n", "\n").replace('\r', '\n'), 200_000)
            .trimEnd('\n').ifEmpty { " " }.count { it == '\n' } + 1
    }
    val searchHits = remember(content, searchQuery) {
        if (searchQuery.isBlank()) emptyList() else searchMatches(content, searchQuery)
    }
    fun jumpSearch(delta: Int) {
        if (searchQuery.isBlank()) { Toast.makeText(ctx, Res.t(R.string.csv_ab07fc5fe5), Toast.LENGTH_SHORT).show(); return }
        if (searchHits.isEmpty()) { Toast.makeText(ctx, Res.t(R.string.dyn_2639a6f51d, searchQuery), Toast.LENGTH_SHORT).show(); return }
        val next = ((searchIndex + delta) % searchHits.size + searchHits.size) % searchHits.size
        searchIndex = next
        val hit = searchHits[next]
        if (editing) {
            editorValue = editorValue.copy(selection = TextRange(hit, hit + searchQuery.length))
            runCatching { editorFocus.requestFocus() }
        } else {
            val line = content.take(hit).count { it == '\n' }
            if (codeWrap) scope.launch { wrapState.animateScrollToItem(line.coerceIn(0, (previewLineCount - 1).coerceAtLeast(0))) }
            else scope.launch { codeScroll.animateScrollTo((line * lineHeightPx).toInt()) }
        }
    }
    LaunchedEffect(content) {
        if (!editing && editorValue.text != content) editorValue = TextFieldValue(content)
    }

    fun load(silent: Boolean = false) {
        if (isNew) { loading = false; return }
        scope.launch {
            if (!silent) { loading = true; error = null; fatal404 = false; previewKind = "text"; imageUrl = null; fontFamily = null }
            try {
                val l = Api.contents(owner, name, path, branch)
                val f = l.file
                if (f == null || l.items.size > 1) { isFile = false; error = Res.t(R.string.csv_4fe3ad9137) }
                else {
                    sha = f.sha
                    fileName = f.name
                    knownSize = f.size
                    val ext = f.name.substringAfterLast('.', "").lowercase()
                    // 图片直接走 raw 地址给 Coil，不再把二进制当文本解码；
                    // 字体先下载到缓存再 Typeface 预览。两者都只请求 contents 一次。
                    if (ext in setOf("png", "jpg", "jpeg", "webp", "gif", "bmp") && f.size in 1..20_000_000) {
                        val raw = f.download_url ?: "https://raw.githubusercontent.com/$owner/$name/${Uri.encode(branch)}/${Api.encPath(path)}"
                        imageUrl = raw
                        imgFile = com.luogen.ghpro.util.GhImage.cached(ctx, owner, name, branch, path)
                        imgFetching = imgFile == null
                        imgFailed = false
                        previewKind = "image"
                        isFile = true
                        fontFamily = null
                        error = null
                        lfsRef = null
                        loading = false
                        return@launch
                    }
                    if (ext in setOf("ttf", "otf") && f.size in 1..20_000_000) {
                        val bytes = Api.fileRaw(owner, name, path, branch)
                        val ptr = parseLfsPointer(String(bytes, Charsets.UTF_8))
                        if (ptr != null) {
                            lfsRef = ptr
                            error = Res.t(R.string.dyn_7d9d1d8de5, ptr.size / 1024 / 1024)
                            loading = false
                            return@launch
                        }
                        val cache = java.io.File(ctx.cacheDir, "font-preview-${f.sha.take(12)}.${ext}")
                        if (!cache.exists() || cache.length() != f.size.toLong()) cache.writeBytes(bytes)
                        fontFamily = FontFamily(Typeface.createFromFile(cache))
                        imageUrl = null
                        previewKind = "font"
                        isFile = true
                        error = null
                        lfsRef = null
                        loading = false
                        return@launch
                    }
                    previewKind = "text"
                    imageUrl = null
                    fontFamily = null
                    isFile = true
                    val text = if (f.size <= 20_000_000) {
                        // contents 接口在 1MB 以内已经带回 base64 内容，直接用，
                        // 不再第二次请求同一个文件；大文件才走 raw。
                        val bytes = if (f.content != null && f.encoding == "base64" && f.size <= 1_000_000) {
                            android.util.Base64.decode(f.content.replace("\n", ""), android.util.Base64.DEFAULT)
                        } else if (f.size <= 1_000_000) {
                            Api.fileContent(owner, name, path, branch).toByteArray(Charsets.UTF_8)
                        } else Api.fileRaw(owner, name, path, branch)
                        if (looksBinary(bytes)) throw java.io.IOException(Res.t(R.string.dyn_1c725c7426, f.size / 1024))
                        String(bytes, Charsets.UTF_8)
                    } else {
                        throw java.io.IOException(Res.t(R.string.dyn_93459d6ad7, f.size / 1024 / 1024))
                    }
                    val ptr = parseLfsPointer(text)
                    if (ptr != null) {
                        lfsRef = ptr
                        error = Res.t(R.string.dyn_cf3b363983, ptr.size / 1024 / 1024)
                        loading = false
                        return@launch
                    }
                    lfsRef = null
                    error = null
                    isFile = true
                    content = text
                    original = text
                    UiCache.fileContent[fileKey] = text
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) {
                if (e is com.luogen.ghpro.data.ApiException && e.code == 404) {
                    // 当前分支没有这个文件时，自动到默认分支再找一次：很多 404 是
                    // 从旧分支的列表点进来、文件后来只保留在默认分支上。
                    val def = runCatching { Api.repo(owner, name).default_branch }.getOrNull()
                    if (def != null && def != branch &&
                        runCatching { Api.contents(owner, name, path, def) }.getOrNull()?.file != null) {
                        Toast.makeText(ctx, Res.t(R.string.dyn_8fccad7e21, def), Toast.LENGTH_SHORT).show()
                        fatal404 = true
                        nav.navigate("file?owner=${Uri.encode(owner)}&repo=${Uri.encode(name)}&branch=${Uri.encode(def)}&path=${Uri.encode(path)}&isNew=0")
                        loading = false
                        return@launch
                    }
                    // 404 不再只丢一句“内容不存在或无权限”：把路径/分支和可做的操作说清楚，
                    // 同时停止每 3 秒自动重试，避免红色报错反复闪。
                    fatal404 = true
                    error = Res.t(R.string.dyn_3c456eca26, path, branch) +
                        Res.t(R.string.csv_763204400e) +
                        Res.t(R.string.csv_ba022002ae) +
                        Res.t(R.string.csv_719b303539)
                } else error = e.message
            }
            loading = false
        }
    }

    LaunchedEffect(path) {
        previewKind = "text"; imageUrl = null; fontFamily = null
        if (!isNew) {
            val cached = UiCache.fileContent[fileKey]
            if (cached != null) { content = cached; original = cached; loading = false; runCatching { load(true) } } else load()
        }
    }
    LaunchedEffect(path) {
        if (!isNew) while (isActive) {
            delay(1_000L)
            if (previewKind == "text" && !editing && !loading && !fatal404 && "$owner/$name|$branch" !in UiCache.deletingCode) runCatching { load(true) }
        }
    }

    fun downloadFile(fileName: String) {
        val ref = lfsRef
        if (ref != null) {
            Toast.makeText(ctx, Res.t(R.string.csv_121c568115), Toast.LENGTH_SHORT).show()
            scope.launch {
                try {
                    val href = Api.lfsDownloadHref(owner, name, ref.oid, ref.size)
                    Downloader.startDownload(ctx, href, fileName, token = Cfg.token, source = Res.t(R.string.csv_0024e6e0ee), repo = "$owner/$name",
                        expectedSize = ref.size,
                        onDone = { },
                        onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
                } catch (e: Exception) { Toast.makeText(ctx, Res.t(R.string.dyn_39af583a9b, e.message), Toast.LENGTH_LONG).show() }
            }
            return
        }
        Toast.makeText(ctx, Res.t(R.string.dyn_0d7b1b509e, fileName), Toast.LENGTH_SHORT).show()
        Downloader.startDownload(ctx, "https://raw.githubusercontent.com/$owner/$name/$branch/${Api.encPath(path)}", fileName, token = Cfg.token,
            source = Res.t(R.string.csv_0024e6e0ee), repo = "$owner/$name", expectedSize = knownSize,
            onDone = { },
            onError = { m -> Toast.makeText(ctx, Res.t(R.string.dyn_f812375b9a, m), Toast.LENGTH_LONG).show() })
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(fileName.substringAfterLast('/'), fontSize = 14.sp, maxLines = 1)
                        Text("$owner/$name · $branch", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    if (isFile && !loading) {
                        if (editing) {
                            IconButton({
                                if (fileName.isBlank() || fileName.endsWith("/")) { scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_c20818ddd0)) }; return@IconButton }
                                scope.launch {
                                    try {
                                        val b64 = android.util.Base64.encodeToString(content.toByteArray(), android.util.Base64.NO_WRAP)
                                        val newPath = fileName.trim()
                                        val renamed = !isNew && newPath != path
                                        // 改名/移动：新路径按新建提交（不传旧 sha），再删除旧路径，避免新旧两个文件并存。
                                        Api.putFile(owner, name, newPath,
                                            message.ifBlank { if (isNew || renamed) "create $newPath" else "update $newPath" },
                                            b64, if (renamed) null else sha, branch)
                                        if (renamed) {
                                            sha?.let { oldSha ->
                                                runCatching { Api.deleteFile(owner, name, path, "remove $path", oldSha, branch) }
                                            }
                                        }
                                        snackbar.showSnackbar(Res.t(R.string.csv_87711e5947))
                                        Cfg.touchRepo("$owner/$name")
                                        editing = false; original = content
                                        if (isNew || renamed) {
                                            // 新建/改名成功后跳到真实文件地址（isNew=0）。
                                            // 不跳的话页面仍按“草稿”逻辑工作：sha 还是旧的空值、path 还是旧路径，
                                            // 再点保存要么重复创建报 422，要么把内容写回旧文件名。
                                            val route = "file?owner=${Uri.encode(owner)}&repo=${Uri.encode(name)}" +
                                                "&branch=${Uri.encode(branch)}&path=${Uri.encode(newPath)}&isNew=0"
                                            runCatching {
                                                val cur = nav.currentDestination
                                                nav.navigate(route) { if (cur != null) popUpTo(cur.id) { inclusive = true } }
                                            }.onFailure { load() }
                                        } else load()
                                    } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_a1820dd95c, e.message)) }
                                }
                            }) { Icon(Icons.Filled.Save, Res.t(R.string.csv_be5fbbe34c), tint = GH.green) }
                        } else {
                            if (previewKind == "text") IconButton({ editing = true }) { Icon(Icons.Filled.Edit, Res.t(R.string.csv_95b351c862)) }
                        }
                        if (previewKind == "text") IconButton({
                            searchOpen = !searchOpen
                            if (!searchOpen) { searchQuery = ""; searchIndex = 0 }
                        }) { Icon(if (searchOpen) Icons.Filled.Close else Icons.Filled.Search, Res.t(R.string.csv_41b545a1ec)) }
                        IconButton({ downloadFile(path.substringAfterLast('/')) }) { Icon(Icons.Filled.Download, Res.t(R.string.csv_f26ef91424)) }
                        if (!isNew) {
                            // 文件级“复制链接 / 分享”：链接指向 GitHub 上的这个文件页面，别人打开就能看。
                            var fileMenu by remember { mutableStateOf(false) }
                            val fileUrl = "https://github.com/$owner/$name/blob/$branch/${Api.encPath(path)}"
                            Box {
                                IconButton({ fileMenu = true }) { Icon(Icons.Filled.MoreVert, Res.t(R.string.csv_fff96edebc)) }
                                DropdownMenu(expanded = fileMenu, onDismissRequest = { fileMenu = false }) {
                                    DropdownMenuItem(text = { Text(Res.t(R.string.csv_879058ce06), fontSize = 13.sp) }, onClick = {
                                        fileMenu = false
                                        copyText(ctx, fileUrl)
                                    })
                                    DropdownMenuItem(text = { Text(Res.t(R.string.dl_share), fontSize = 13.sp) }, onClick = {
                                        fileMenu = false
                                        val send = Intent(android.content.Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(android.content.Intent.EXTRA_TEXT, fileUrl)
                                        }
                                        runCatching { ctx.startActivity(Intent.createChooser(send, Res.t(R.string.dl_share))) }
                                    })
                                }
                            }
                        }
                        if (!isNew) {
                            IconButton(enabled = !deletingFile, onClick = { confirmDelete = true }) {
                                if (deletingFile) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Filled.Delete, Res.t(R.string.csv_2f4aaddde3), tint = GH.red)
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            if (previewKind == "text" && searchOpen && !loading && error == null) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it; searchIndex = 0 },
                        modifier = Modifier.weight(1f).height(48.dp).focusRequester(searchFocus),
                        singleLine = true,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                        placeholder = { Text(Res.t(R.string.csv_020009f0c9), fontSize = 11.sp) },
                        leadingIcon = { Icon(Icons.Filled.Search, null, Modifier.size(16.dp)) }
                    )
                    Text(if (searchQuery.isBlank()) Res.t(R.string.csv_5f85f3207a) else Res.t(R.string.dyn_949c8de754, searchHits.size),
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp))
                    IconButton({ jumpSearch(-1) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.KeyboardArrowUp, Res.t(R.string.csv_590b5957b8), Modifier.size(18.dp))
                    }
                    IconButton({ jumpSearch(1) }, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Filled.KeyboardArrowDown, Res.t(R.string.csv_23d0eed8b1), Modifier.size(18.dp))
                    }
                }
            }
            when {
                loading -> LoadingBox()
                error != null -> Column {
                    ErrorBox(error)
                    Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { load() }) { Text(Res.t(R.string.csv_64ca9bab92)) }
                        OutlinedButton(onClick = { downloadFile(path.substringAfterLast('/')) }) { Text(Res.t(R.string.csv_49a31e0297)) }
                    }
                }
                else -> {
                    if (previewKind == "image" && imageUrl != null) {
                        LaunchedEffect(imageUrl, imgNonce) {
                            if (imgFile != null) return@LaunchedEffect
                            imgFetching = true
                            imgFailed = false
                            val got = com.luogen.ghpro.util.GhImage.load(ctx, owner, name, branch, path, imageUrl)
                            imgFile = got
                            imgFailed = got == null
                            imgFetching = false
                        }
                        Box(Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.Center) {
                            when {
                                imgFile != null -> AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(imgFile).crossfade(true).build(),
                                    contentDescription = fileName,
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                                imgFetching -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(Modifier.size(26.dp), strokeWidth = 2.5.dp)
                                    Spacer(Modifier.height(10.dp))
                                    Text(Res.t(R.string.img_loading), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(Res.t(R.string.img_load_failed), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        OutlinedButton(onClick = { imgNonce++ }) { Text(Res.t(R.string.csv_64ca9bab92)) }
                                        OutlinedButton(onClick = { downloadFile(path.substringAfterLast('/')) }) { Text(Res.t(R.string.csv_49a31e0297)) }
                                        }
                                }
                            }
                        }
                    } else if (previewKind == "font" && fontFamily != null) {
                        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
                            Text(Res.t(R.string.csv_1571045833), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Text(Res.t(R.string.csv_deff2b4a72), fontFamily = fontFamily, fontSize = 28.sp, lineHeight = 38.sp)
                            Spacer(Modifier.height(12.dp))
                            Text(fileName, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    } else if (editing) {
                        OutlinedTextField(
                            value = fileName, onValueChange = { fileName = it },
                            label = { Text(Res.t(R.string.csv_96477622da)) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = message, onValueChange = { message = it },
                            label = { Text(Res.t(R.string.csv_106ef0356a)) },
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = editorValue,
                            onValueChange = { editorValue = it; content = it.text },
                            modifier = Modifier.fillMaxWidth().weight(1f).padding(10.dp).focusRequester(editorFocus),
                            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 17.sp),
                            visualTransformation = SyntaxTransformation(fileName, if (searchOpen) searchQuery else ""),
                            placeholder = { Text(Res.t(R.string.csv_5ee90d96ca), fontSize = 12.sp) }
                        )
                    } else {
                        // 自动换行是默认开启的，并持久化；换行模式逐行渲染，行号与代码首行严格同行。
                        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(if (codeWrap) Res.t(R.string.csv_e49add9695) else Res.t(R.string.csv_0ff7cb71a6), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.weight(1f))
                            Switch(checked = codeWrap, onCheckedChange = { codeWrap = it; Cfg.codeWrap = it },
                                modifier = Modifier.height(30.dp))
                        }
                        val display = safePreview(content.replace("\r\n", "\n").replace('\r', '\n'), 200_000)
                            .trimEnd('\n')
                        val shown = display.ifEmpty { " " }
                        val lines = shown.split('\n')
                        val codeStyle = androidx.compose.ui.text.TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                        if (content.length > 200_000) {
                            Text(Res.t(R.string.csv_b2eccbd3c8),
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp))
                        }
                        if (codeWrap) {
                            LazyColumn(state = wrapState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 8.dp)) {
                                items(lines.size) { idx ->
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                                        Text("${idx + 1}",
                                            style = codeStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.widthIn(min = 32.dp).padding(end = 8.dp),
                                            textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                            softWrap = false)
                                        Text(highlightCode(lines[idx].ifEmpty { " " }, fileName, if (searchOpen) searchQuery else ""),
                                            style = codeStyle, softWrap = true, modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(codeScroll).padding(8.dp)) {
                                Row(Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(end = 8.dp)) {
                                        Text((1..lines.size).joinToString("\n") { "$it" },
                                            style = codeStyle,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            softWrap = false)
                                    }
                                    Box(Modifier.weight(1f).horizontalScroll(codeHScroll)) {
                                        Text(highlightCode(shown, fileName, if (searchOpen) searchQuery else ""),
                                            style = codeStyle, softWrap = false)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (editing) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        content = original
                        editorValue = TextFieldValue(original)
                        editing = false
                    }) { Text(Res.t(R.string.csv_625fb26b4b), fontSize = 12.sp) }
                    Text(Res.t(R.string.dyn_69de18268a, (content.length - original.length)), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically))
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(Res.t(R.string.csv_53518c22f5)) },
            text = { Text(Res.t(R.string.dyn_5f437a96a3, path)) },
            confirmButton = {
                TextButton(enabled = !deletingFile, onClick = {
                    confirmDelete = false
                    deletingFile = true
                    val delKey = "$owner/$name|$branch"
                    UiCache.deletingCode.add(delKey)
                    // 等 GitHub 真正删除成功后再返回并移除缓存；失败就留在当前文件页，
                    // 用户能看到文件仍在，不会出现“先消失又回来”。
                    scope.launch {
                        try {
                            val realSha = sha ?: Api.fileItem(owner, name, path, branch).sha
                            Api.deleteFile(owner, name, path, "delete $path", realSha, branch)
                            Cfg.touchRepo("$owner/$name")
                            UiCache.fileContent.remove(fileKey)
                            UiCache.codeListing.keys.filter { it.startsWith("$owner/$name|") }.forEach { k ->
                                val d = UiCache.codeListing[k] ?: return@forEach
                                UiCache.codeListing[k] = d.copy(items = d.items.filter { it.path != path })
                            }
                            Toast.makeText(ctx, Res.t(R.string.dyn_fa56af5604, path), Toast.LENGTH_LONG).show()
                            nav.popBackStackSafe()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, Res.t(R.string.dyn_7fca1a25ff, e.message), Toast.LENGTH_LONG).show()
                        } finally {
                            deletingFile = false
                            UiCache.deletingCode.remove(delKey)
                        }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}

/** 代码页里当作图片预览的扩展名；其余一律还是灰色文件图标。 */
private val CODE_IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "ico", "avif")

private fun isCodeImageName(name: String): Boolean =
    name.substringAfterLast('.', "").lowercase() in CODE_IMAGE_EXTS

@Composable
private fun PlaceholderFileIcon() {
    Icon(Icons.Filled.InsertDriveFile, null, Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * 文件列表左侧图标：目录是文件夹；图片文件显示真实缩略图（仍是 18dp）。
 * 缩略图背后始终垫灰色文件图标：加载中/失败/不是真图片都还是原图标，不出现空白格，也不改行高。
 * 图片字节由 GhImage 抓（api → 镜像 → 原始），抓到的落本地缓存，第二次进来不用再联网。
 */
@Composable
private fun RepoFileIcon(
    isDir: Boolean,
    path: String,
    fileName: String,
    size: Long,
    owner: String,
    repo: String,
    branch: String
) {
    if (isDir) {
        Icon(Icons.Filled.Folder, null, Modifier.size(18.dp), tint = GH.blue)
        return
    }
    // 只给体积正常（1B ~ 8MB）的图片取缩略图；超大文件仍旧显示图标，避免滚动列表时猛拉流量。
    if (!isCodeImageName(fileName) || size !in 1L..(8L * 1024 * 1024)) {
        PlaceholderFileIcon()
        return
    }
    val ctx = LocalContext.current
    var file by remember(owner, repo, branch, path) {
        mutableStateOf(com.luogen.ghpro.util.GhImage.cached(ctx, owner, repo, branch, path))
    }
    LaunchedEffect(owner, repo, branch, path) {
        if (file == null) file = com.luogen.ghpro.util.GhImage.load(ctx, owner, repo, branch, path, mirrorCount = 1)
    }
    Box(Modifier.size(18.dp)) {
        PlaceholderFileIcon()
        file?.let { f ->
            AsyncImage(
                model = ImageRequest.Builder(ctx).data(f).crossfade(120).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(3.dp))
            )
        }
    }
}
