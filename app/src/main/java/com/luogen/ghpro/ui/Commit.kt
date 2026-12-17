package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.GitCommit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommitDetailScreen(nav: NavController, owner: String, name: String, sha: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var c by remember { mutableStateOf<GitCommit?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }

    suspend fun load() {
        try {
            c = Api.commitDetail(owner, name, sha)
            error = null
        } catch (e: Exception) {
            error = e.message
        }
        loading = false
    }
    LaunchedEffect(sha) { load() }

    fun copy(text: String, tip: String) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(ClipData.newPlainText(Res.t(R.string.csv_79d3abe929), text))
        Toast.makeText(ctx, tip, Toast.LENGTH_SHORT).show()
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = {
                    Column(Modifier.clickable { nav.navigate("repo/$owner/$name") }) {
                        Text(Res.t(R.string.dyn_05285f795f, sha.take(7)), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("$owner/$name", fontSize = 11.sp, color = GH.blue)
                            Spacer(Modifier.width(4.dp))
                            Text(Res.t(R.string.csv_7d3d28b5ff), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    val fullLink = c?.html_url?.takeIf { it.isNotBlank() } ?: githubUrl("$owner/$name", "/commit/$sha")
                    IconButton({ copy(fullLink, Res.t(R.string.wv_link_copied)) }) { Icon(Icons.Filled.ContentCopy, Res.t(R.string.csv_ac51a4154c)) }
                    IconButton({ openExternalBrowser(ctx, c?.html_url) }) { Icon(Icons.Filled.OpenInNew, Res.t(R.string.csv_7caef7e098)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        when {
            loading -> LoadingBox()
            error != null -> ErrorBox(error) { scope.launch { load() } }
            c == null -> EmptyBox(Res.t(R.string.csv_eb39f6e3c5))
            else -> {
                val cm = c!!
                LazyColumn(Modifier.fillMaxSize().padding(pad)) {
                    item {
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(14.dp)) {
                            // 提交信息按纯文本展示：#、-、> 开头是常见生成式提交内容，不能被 Markdown 误渲染成标题/列表/引用。
                            Text(cm.commit?.message ?: Res.t(R.string.csv_951a339c52), fontSize = 14.sp, lineHeight = 20.sp,
                                color = MaterialTheme.colorScheme.onSurface)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Avatar(cm.author?.avatar_url, 28)
                                Spacer(Modifier.width(8.dp))
                                Column {
                                    Text(cm.commit?.author?.name ?: cm.author?.login ?: "", fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                    Text(fullTime(cm.commit?.author?.date), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(Modifier.weight(1f))
                                Text("+${cm.stats?.additions ?: 0}", fontSize = 11.sp, color = GH.green)
                                Spacer(Modifier.width(6.dp))
                                Text("-${cm.stats?.deletions ?: 0}", fontSize = 11.sp, color = GH.red)
                            }
                        }
                        Divider1()
                    }
                    item {
                        Text(Res.t(R.string.dyn_0156e5a911, cm.files?.size ?: 0), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(14.dp, 10.dp))
                    }
                    items(cm.files ?: emptyList(), key = { it.filename }) { f ->
                        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(f.filename, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Text("+${f.additions}", fontSize = 10.sp, color = GH.green)
                                Spacer(Modifier.width(5.dp))
                                Text("-${f.deletions}", fontSize = 10.sp, color = GH.red)
                                IconButton({ copy(f.raw_url ?: "", Res.t(R.string.csv_b0ae0a07c1)) }, modifier = Modifier.size(28.dp)) {
                                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                            if (!f.patch.isNullOrBlank()) {
                                Box(
                                    Modifier.fillMaxWidth().padding(top = 5.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                        .horizontalScroll(rememberScrollState())
                                        .padding(8.dp)
                                ) {
                                    Text(f.patch!!, fontFamily = FontFamily.Monospace, fontSize = 10.sp,
                                        lineHeight = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                                }
                            } else {
                                Text(Res.t(R.string.csv_42464c3fe0), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
