package com.luogen.ghpro.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Repo

/** 桌面快捷方式“新建议题”先选仓库：选中后进入该仓库的新建议题表单。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewIssuePickScreen(nav: NavController) {
    var mine by remember { mutableStateOf(UiCache.pickMine) }
    var starred by remember { mutableStateOf(UiCache.pickStarred) }
    var loading by remember { mutableStateOf(mine.isEmpty() && starred.isEmpty()) }
    val listState: LazyListState = rememberLazyListState(
        initialFirstVisibleItemIndex = UiCache.pickIndex,
        initialFirstVisibleItemScrollOffset = UiCache.pickOffset
    )

    // 已有内存缓存就直接显示，不再重新请求；返回时列表数据与滚动位置都保留。
    LaunchedEffect(Unit) {
        if (mine.isNotEmpty() || starred.isNotEmpty()) return@LaunchedEffect
        loading = true
        runCatching { Api.myRepos(1, 100).items }.onSuccess { mine = it; UiCache.pickMine = it }
        runCatching { Api.starred(1).items }.onSuccess { starred = it; UiCache.pickStarred = it }
        loading = false
    }

    // 离开页面时把滚动位置存进内存缓存，下次进入仍停在原处。
    DisposableEffect(Unit) {
        onDispose {
            UiCache.pickIndex = listState.firstVisibleItemIndex
            UiCache.pickOffset = listState.firstVisibleItemScrollOffset
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.shortcut_newissue)) },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, stringResource(R.string.back))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (Cfg.token.isNullOrBlank()) {
                Text(
                    stringResource(R.string.err_unauthorized),
                    fontSize = 13.sp,
                    modifier = Modifier.padding(16.dp)
                )
                return@Column
            }
            if (loading) { LoadingBox(); return@Column }
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                item { Text(stringResource(R.string.pick_issue_repo_mine), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                items(mine.take(50)) { r -> RepoPickRow(r) { nav.navigate("newissue/${r.full_name}") } }
                val others = starred.filter { s -> s.full_name !in mine.map { it.full_name } }
                if (others.isNotEmpty()) {
                    item { Text(stringResource(R.string.pick_issue_repo_starred), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
                    items(others.take(50)) { r -> RepoPickRow(r) { nav.navigate("newissue/${r.full_name}") } }
                }
            }
        }
    }
}

@Composable
private fun RepoPickRow(repo: Repo, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Avatar(repo.owner?.avatar_url, 26, name = repo.owner?.login ?: repo.full_name.substringBefore("/"))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.fillMaxWidth()) {
            Text(repo.full_name, fontSize = 13.sp, maxLines = 1)
            repo.description?.let { Text(it, fontSize = 10.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
