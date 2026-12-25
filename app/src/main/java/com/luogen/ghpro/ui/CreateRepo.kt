package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Repo
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateRepoScreen(nav: NavController) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    // 与编辑页同一套仓库名校验：只允许英文、数字、-、_、.，最长 100 字符，避免中文名/空格直接吃 GitHub 422。
    val nameInvalid = name.trim().isNotEmpty() && !name.trim().matches(Regex("^[A-Za-z0-9._-]{1,100}$"))
    var desc by rememberSaveable { mutableStateOf("") }
    var private by rememberSaveable { mutableStateOf(false) }
    var autoInit by rememberSaveable { mutableStateOf(true) }
    var homepage by rememberSaveable { mutableStateOf("") }
    var topics by rememberSaveable { mutableStateOf("") }
    var gitignore by rememberSaveable { mutableStateOf("") }
    var license by rememberSaveable { mutableStateOf("") }
    var customLicense by rememberSaveable { mutableStateOf("") }
    var showCustomLicense by rememberSaveable { mutableStateOf(false) }
    var hasIssues by rememberSaveable { mutableStateOf(true) }
    var hasWiki by rememberSaveable { mutableStateOf(false) }
    var hasProjects by rememberSaveable { mutableStateOf(true) }
    var hasDiscussions by rememberSaveable { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var licMenu by remember { mutableStateOf(false) }
    var igMenu by remember { mutableStateOf(false) }
    var licenses by remember { mutableStateOf(FALLBACK_LICENSES) }
    var ignores by remember { mutableStateOf(FALLBACK_IGNORES) }
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        runCatching { Api.licenses() }.onSuccess { l ->
            if (l.isNotEmpty()) licenses = (l.map { it.key to it.name } + FALLBACK_LICENSES).distinctBy { it.first }
        }
        runCatching { Api.gitignoreTemplates() }.onSuccess { g ->
            if (g.isNotEmpty()) ignores = (g + FALLBACK_IGNORES).distinct()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(Res.t(R.string.csv_f140063f7a), fontSize = 15.sp) },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    TextButton(enabled = name.isNotBlank() && !nameInvalid && !busy, onClick = {
                        scope.launch {
                            busy = true
                            try {
                                val repo = Api.createRepo(name.trim(), desc.trim(), private, autoInit,
                                    homepage.trim().ifBlank { null }, gitignore.ifBlank { null }, license.ifBlank { null },
                                    hasIssues, hasWiki, hasProjects, hasDiscussions)
                                Cfg.touchRepo(repo.full_name)
                                // 用 markWatch 记时间戳，设置里的监听列表才能把新建的仓库排到最上面
                                Cfg.markWatch(repo.full_name, true)
                                UiCache.invalidateHome()
                                Bus.poke()
                                android.widget.Toast.makeText(ctx, Res.t(R.string.dyn_71deb2a685, repo.full_name), android.widget.Toast.LENGTH_LONG).show()
                                nav.popBackStackSafe()
                                // topics / 自定义 LICENSE 放到后台补写，不再卡住建库后的等待
                                val ownerLogin = repo.owner?.login ?: ""
                                val ts = topics.split(",", "，").map { it.trim() }.filter { it.isNotBlank() }
                                val lic = customLicense
                                val repoName = repo.name
                                val branch = repo.default_branch
                                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO).launch {
                                    if (ts.isNotEmpty()) {
                                        runCatching { Api.setTopics(ownerLogin, repoName, ts) }
                                            .onFailure { e -> android.widget.Toast.makeText(ctx, Res.t(R.string.dyn_a1820dd95c, e.message), android.widget.Toast.LENGTH_LONG).show() }
                                    }
                                    if (lic.isNotBlank()) {
                                        runCatching {
                                            Api.putFile(ownerLogin, repoName, "LICENSE", "Add LICENSE",
                                                android.util.Base64.encodeToString(lic.toByteArray(), android.util.Base64.NO_WRAP), null, branch)
                                        }.onFailure { e -> android.widget.Toast.makeText(ctx, Res.t(R.string.dyn_a1820dd95c, e.message), android.widget.Toast.LENGTH_LONG).show() }
                                    }
                                    Bus.poke()
                                }
                            } catch (e: Exception) {
                                snackbar.showSnackbar(Res.t(R.string.dyn_d832132e6d, e.message))
                            }
                            busy = false
                        }
                    }) {
                        if (busy) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        else Text(Res.t(R.string.csv_d9ac9228e8))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(14.dp)) {
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_b81ec116eb)) }, singleLine = true,
                isError = nameInvalid,
                supportingText = if (nameInvalid) { { Text(Res.t(R.string.csv_6bf42e2457), fontSize = 11.sp, color = GH.red) } } else null)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(desc, { desc = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_3bdd08adab)) }, minLines = 2)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(homepage, { homepage = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_752551744d)) }, singleLine = true)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(topics, { topics = it }, Modifier.fillMaxWidth(),
                label = { Text(Res.t(R.string.csv_1b8130fbe6)) }, singleLine = true)
            Spacer(Modifier.height(12.dp))
            SwitchRow(Res.t(R.string.csv_eb262865d1), private) { private = it }
            SwitchRow(Res.t(R.string.csv_f90af77687), autoInit) { autoInit = it }

            Spacer(Modifier.height(12.dp))
            Text(Res.t(R.string.csv_cb58411b74), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))

            // 许可证下拉
            Box {
                OutlinedCard(
                    onClick = { licMenu = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Res.t(R.string.csv_bda9e39d9c), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(license.ifBlank { Res.t(R.string.csv_edbbf2f3b4) }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded = licMenu, onDismissRequest = { licMenu = false }) {
                    DropdownMenuItem(text = { Text(Res.t(R.string.csv_edbbf2f3b4)) }, onClick = { license = ""; licMenu = false })
                    licenses.forEach { (k, v) ->
                        DropdownMenuItem(text = { Text(v, fontSize = 13.sp) }, onClick = { license = k; licMenu = false })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            // .gitignore 下拉
            Box {
                OutlinedCard(
                    onClick = { igMenu = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Res.t(R.string.csv_577d20e3e6), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(gitignore.ifBlank { Res.t(R.string.csv_edbbf2f3b4) }, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        Icon(Icons.Filled.ArrowDropDown, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                DropdownMenu(expanded = igMenu, onDismissRequest = { igMenu = false }) {
                    DropdownMenuItem(text = { Text(Res.t(R.string.csv_edbbf2f3b4)) }, onClick = { gitignore = ""; igMenu = false })
                    ignores.forEach { g ->
                        DropdownMenuItem(text = { Text(g, fontSize = 13.sp) }, onClick = { gitignore = g; igMenu = false })
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            SwitchRow(Res.t(R.string.csv_7ffe50396a), showCustomLicense) { showCustomLicense = it }
            if (showCustomLicense) {
                OutlinedTextField(customLicense, { customLicense = it }, Modifier.fillMaxWidth(),
                    label = { Text(Res.t(R.string.csv_cfc662d64a)) }, minLines = 4)
                Spacer(Modifier.height(6.dp))
                Text(Res.t(R.string.csv_99c30adce7), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Spacer(Modifier.height(12.dp))
            Text(Res.t(R.string.csv_b9613078b8), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            SwitchRow(Res.t(R.string.csv_5aafc239ba), hasIssues) { hasIssues = it }
            SwitchRow(Res.t(R.string.csv_497152493c), hasWiki) { hasWiki = it }
            SwitchRow(Res.t(R.string.csv_cdaf10183c), hasProjects) { hasProjects = it }
            SwitchRow(Res.t(R.string.csv_8a22811eac), hasDiscussions) { hasDiscussions = it }
            Spacer(Modifier.height(14.dp))
            Text(Res.t(R.string.csv_cd4363611e), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(40.dp))
        }
    }
}

val FALLBACK_LICENSES = listOf(
    "mit" to "MIT License",
    "apache-2.0" to "Apache License 2.0",
    "gpl-3.0" to "GNU GPLv3",
    "agpl-3.0" to "GNU AGPLv3",
    "lgpl-3.0" to "GNU LGPLv3",
    "mpl-2.0" to "Mozilla Public License 2.0",
    "bsd-3-clause" to "BSD 3-Clause",
    "bsd-2-clause" to "BSD 2-Clause",
    "unlicense" to "The Unlicense",
    "cc0-1.0" to "CC0 1.0",
    "epl-2.0" to "EPL 2.0"
)

val FALLBACK_IGNORES = listOf("Android", "Kotlin", "Java", "Python", "Node", "JavaScript", "TypeScript",
    "Go", "Rust", "Swift", "C++", "C", "Gradle", "JetBrains", "VisualStudio", "Xcode", "macOS", "Linux", "Windows")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditRepoScreen(nav: NavController, owner: String, name: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var repo by remember { mutableStateOf<Repo?>(null) }
    var newName by remember { mutableStateOf(name) }
    var desc by rememberSaveable { mutableStateOf("") }
    var homepage by rememberSaveable { mutableStateOf("") }
    var topics by rememberSaveable { mutableStateOf("") }
    var private by rememberSaveable { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    var hasIssues by rememberSaveable { mutableStateOf(true) }
    var hasWiki by rememberSaveable { mutableStateOf(false) }
    var hasProjects by rememberSaveable { mutableStateOf(true) }
    var hasDiscussions by rememberSaveable { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var screenActive by remember { mutableStateOf(true) }
    val snackbar = remember { SnackbarHostState() }
    // 保存必须脱离本页生命周期：用户点保存后按返回，保存继续在后台完成，
    // 但不能再执行 popBackStack，否则会把已经返回的仓库页也弹掉，直接回到首页。
    DisposableEffect(Unit) { onDispose { screenActive = false } }

    fun loadRepo() {
        loading = true; loadError = null
        scope.launch {
            runCatching { Api.repo(owner, name) }
                .onSuccess {
                    repo = it
                    newName = it.name
                    desc = it.description ?: ""
                    homepage = it.homepage ?: ""
                    topics = it.topics?.joinToString(", ") ?: ""
                    private = it.isPrivate
                    archived = it.archived
                    hasIssues = it.has_issues
                    hasWiki = it.has_wiki
                    hasProjects = it.has_projects
                    hasDiscussions = it.has_discussions
                }
                .onFailure { e -> loadError = e.message ?: Res.t(R.string.csv_d754781077) }
            loading = false
        }
    }

    LaunchedEffect(owner, name) { loadRepo() }

    val typedName = newName.trim()
    // GitHub 仓库名只接受 ASCII：英文、数字、-、_、.；中文/空格/emoji 会直接 422。
    val nameInvalid = typedName.isNotEmpty() && (
        !typedName.matches(Regex("^[A-Za-z0-9._-]{1,100}$")) ||
            typedName == "." || typedName == ".." || typedName.endsWith(".git")
        )

    fun saveRepo(keepName: Boolean = false) {
        val r = repo ?: return
        // 名称留空时保持当前名称，绝不把空字符串发给 GitHub；这是之前 422 Validation Failed 的根因。
        val targetName = if (keepName) r.name.ifBlank { name } else typedName.ifBlank { r.name.ifBlank { name } }
        if (nameInvalid && !keepName) {
            scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_801b91bbeb)) }
            return
        }
        if (desc.length > 350) {
            scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_a6ce3aeeac)) }
            return
        }
        val topicList = topics.split(",", "，", " ")
            .map { it.trim().lowercase() }
            .filter { it.isNotBlank() }
            .distinct()
        val badTopic = topicList.firstOrNull { !it.matches(Regex("[a-z0-9][a-z0-9-]{0,49}")) }
        if (badTopic != null) {
            scope.launch { snackbar.showSnackbar(Res.t(R.string.dyn_01d9bd3145, badTopic)) }
            return
        }
        if (topicList.size > 20) {
            scope.launch { snackbar.showSnackbar(Res.t(R.string.csv_0703649238)) }
            return
        }
        val topicsChanged = topicList.sorted() != r.topics.orEmpty().map { it.lowercase() }.sorted()
        Bus.actions.launch {
            busy = true
            try {
                // 归档会让仓库变成只读；要同时改 Topics 和归档时，先把 Topics 写进去。
                if (topicsChanged && archived) Api.setTopics(owner, name, topicList)
                val fields = mutableMapOf<String, Any?>(
                    "description" to desc.trim(),
                    "homepage" to homepage.trim(),
                    "private" to private,
                    "archived" to archived,
                    "has_issues" to hasIssues,
                    "has_wiki" to hasWiki,
                    "has_projects" to hasProjects,
                    "has_discussions" to hasDiscussions
                )
                if (!keepName && targetName != name) fields["name"] = targetName
                // 改名和所有开关一次 PATCH 完成，避免先改名成功、后一步失败留下半套状态。
                val saved = Api.patchRepo(owner, name, fields)
                val savedKey = (saved.owner?.login ?: owner) + "/" + saved.name
                UiCache.repoData[savedKey] = saved
                if (savedKey != "$owner/$name") UiCache.repoData.remove("$owner/$name")
                if (!saved.has_discussions) UiCache.repoDiscussions.remove(savedKey)
                Bus.repoChanged()
                if (topicsChanged && !archived) {
                    try { Api.setTopics(owner, saved.name, topicList) }
                    catch (e: Exception) {
                        throw IllegalStateException(Res.t(R.string.dyn_5149a5abe2, e.message), e)
                    }
                }
                Bus.poke()
                newName = saved.name
                android.widget.Toast.makeText(
                    ctx,
                    if (keepName) Res.t(R.string.dyn_55a444ce90, saved.name) else Res.t(R.string.csv_96aeec84ce),
                    android.widget.Toast.LENGTH_SHORT
                ).show()
                if (!screenActive) return@launch
                if (saved.name != name) {
                    // 改名后旧 URL 已经不存在，直接替换掉旧仓库页，避免返回后 404
                    nav.popBackStack("repo/$owner/$name", inclusive = true)
                    nav.navigate("repo/$owner/${saved.name}")
                } else {
                    nav.popBackStackSafe()
                }
            } catch (e: Exception) {
                val msg = Res.t(R.string.dyn_a1820dd95c, e.message)
                if (screenActive) snackbar.showSnackbar(msg, duration = SnackbarDuration.Long)
                else android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_LONG).show()
            } finally {
                busy = false
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(Res.t(R.string.dyn_9f566cdf77, owner, name), fontSize = 14.sp) },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    TextButton(enabled = !busy && repo != null && !nameInvalid, onClick = { saveRepo() }) {
                        Text(if (busy) Res.t(R.string.csv_9b5d32d18c) else Res.t(R.string.csv_be5fbbe34c))
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        if (loading) { LoadingBox(); return@Scaffold }
        if (loadError != null) { ErrorBox(loadError) { loadRepo() }; return@Scaffold }
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(14.dp)) {
            Text(Res.t(R.string.csv_dbf6aa2e85) + (repo?.full_name ?: "$owner/$name"), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                newName, { newName = it }, Modifier.fillMaxWidth(),
                label = { Text(Res.t(R.string.csv_7f3d055734)) },
                isError = nameInvalid,
                supportingText = {
                    Text(
                        if (nameInvalid) Res.t(R.string.csv_6bf42e2457)
                        else Res.t(R.string.csv_18d00d7d23)
                    )
                },
                singleLine = true
            )
            if (nameInvalid) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = { newName = repo?.name ?: name },
                        contentPadding = PaddingValues(0.dp)
                    ) { Text(Res.t(R.string.csv_f961c15b26), color = GH.blue) }
                    Spacer(Modifier.width(10.dp))
                    TextButton(
                        onClick = { saveRepo(keepName = true) },
                        contentPadding = PaddingValues(0.dp)
                    ) { Text(Res.t(R.string.csv_56894d83b3), color = GH.blue) }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(desc, { desc = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_3bdd08adab)) }, minLines = 2)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(homepage, { homepage = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_b04ec75cde)) }, singleLine = true)
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(topics, { topics = it }, Modifier.fillMaxWidth(), label = { Text(Res.t(R.string.csv_fd1f72797e)) }, singleLine = true)
            Spacer(Modifier.height(10.dp))
            SwitchRow(Res.t(R.string.csv_3dc5185d81), private) { private = it }
            SwitchRow(Res.t(R.string.csv_e0b50a4f1b), archived) { archived = it }
            SwitchRow(Res.t(R.string.feature_issues), hasIssues) { hasIssues = it }
            SwitchRow(Res.t(R.string.feature_wiki), hasWiki) { hasWiki = it }
            SwitchRow(Res.t(R.string.feature_projects), hasProjects) { hasProjects = it }
            SwitchRow(Res.t(R.string.feature_discussions), hasDiscussions) { hasDiscussions = it }
            Spacer(Modifier.height(16.dp))
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Text(Res.t(R.string.csv_3bb44d3824), color = GH.red)
            }
            Spacer(Modifier.height(40.dp))
        }
    }

    if (confirmDelete) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(Res.t(R.string.csv_1950599b0e)) },
            text = {
                Column {
                    Text(Res.t(R.string.dyn_69f38494b3, owner, name), fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(input, { input = it }, label = { Text(name) }, singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(Res.t(R.string.csv_347a861d5f), fontSize = 12.sp) },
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
                        try {
                            Api.deleteRepo(owner, name)
                            confirmDelete = false
                            Bus.poke()
                            snackbar.showSnackbar(Res.t(R.string.csv_0a8bab8f53))
                            nav.navigate("home") { popUpTo("home") { inclusive = true } }
                        } catch (e: Exception) { snackbar.showSnackbar(Res.t(R.string.dyn_fc4d4c7bed, e.message)) }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}
