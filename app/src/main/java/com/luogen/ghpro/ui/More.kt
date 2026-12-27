package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.luogen.ghpro.WebViewActivity
import com.luogen.ghpro.data.Api
import kotlinx.coroutines.launch

private data class MoreFeature(
    val title: String,
    val desc: String,
    val icon: ImageVector,
    val load: suspend () -> String,
    val actionLabel: String? = null,
    val action: (suspend () -> String?)? = null,
    val link: String? = null,
    val note: String? = null,
    val scope: String = Res.t(R.string.csv_c9d522fe73),
    val emptyText: String = Res.t(R.string.csv_4fba1a220b),
    val errorHint: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserMoreScreen(nav: NavController) {
    val ctx = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var creatingGist by remember { mutableStateOf(false) }
    var gistVersion by remember { mutableStateOf(0) }
    val features = listOf(
        MoreFeature(Res.t(R.string.csv_6c92bfdbf1), Res.t(R.string.csv_17228a71dc), Icons.Filled.Code, {
            Api.raw("/gists", query = mapOf("per_page" to "30"))
        }, link = "https://gist.github.com/", scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_77d29083e7),
            errorHint = Res.t(R.string.csv_7f714d67a9)),
        MoreFeature(Res.t(R.string.csv_8b496179d9), Res.t(R.string.csv_75ea59366a), Icons.Filled.Group, {
            orgsTeams()
        }, link = "https://github.com/settings/organizations", scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_4fd0870c8d),
            errorHint = Res.t(R.string.csv_1e7d238b0d)),
        MoreFeature(Res.t(R.string.csv_5cc938c178), Res.t(R.string.csv_696d697659), Icons.Filled.Storage, {
            packages()
        }, scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_d2b8c2c458),
            errorHint = Res.t(R.string.csv_c6202c0e40)),
        MoreFeature(Res.t(R.string.more_marketplace), Res.t(R.string.csv_5e16b66d12), Icons.Filled.Extension, {
            val purchases = runCatching { Api.raw("/user/marketplace_purchases", query = mapOf("per_page" to "30")) }.getOrElse { "[]" }
            JsonObject().apply {
                add("marketplace_purchases", JsonParser.parseString(purchases))
                addProperty("installations_api", Res.t(R.string.csv_482cd54c08))
                addProperty("manage_url", "https://github.com/settings/installations")
            }.toString()
        }, link = "https://github.com/settings/installations", scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_b2988b42ba),
            errorHint = Res.t(R.string.csv_a194972718)),
        MoreFeature(Res.t(R.string.csv_7280cd81df), Res.t(R.string.csv_61120bf913), Icons.Filled.Cloud, {
            Api.raw("/user/codespaces", query = mapOf("per_page" to "30"))
        }, link = "https://github.com/codespaces", scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_06a4437eb6),
            errorHint = Res.t(R.string.csv_10e85e3ab5)),
        MoreFeature(Res.t(R.string.csv_1e28f1b2fa), Res.t(R.string.csv_61f24e7cc7), Icons.Filled.Security, {
            Api.raw("/advisories", query = mapOf("per_page" to "20"))
        }, link = "https://github.com/advisories", scope = Res.t(R.string.csv_2be75b1044),
            emptyText = Res.t(R.string.csv_fd704a0367),
            errorHint = Res.t(R.string.csv_804533f65e))
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Column { Text(Res.t(R.string.csv_1da479ee3f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(Res.t(R.string.csv_bddfce47b8), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = {
                    IconButton({ creatingGist = true }) { Icon(Icons.Filled.Add, Res.t(R.string.csv_5092c7200a)) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(Res.t(R.string.csv_1463543d47),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp))
            }
            item {
                Card(Modifier.fillMaxWidth().clickable { nav.navigate("subs") },
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Notifications, null, Modifier.size(24.dp), tint = GH.blue)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Res.t(R.string.csv_2d1c66bdf3), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Text(Res.t(R.string.csv_fe168098bf), fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Text(Res.t(R.string.csv_84b2bd4a95), fontSize = 11.sp, color = GH.blue)
                    }
                }
            }
            items(features, key = { it.link ?: it.title }) { f -> MoreCard(f, gistVersion) }
        }
    }
    if (creatingGist) {
        var desc by remember { mutableStateOf("") }
        var filename by remember { mutableStateOf("snippet.md") }
        var body by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) creatingGist = false },
            title = { Text(Res.t(R.string.csv_5092c7200a)) },
            text = {
                Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(filename, { filename = it }, label = { Text(Res.t(R.string.csv_77f12cc991)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(desc, { desc = it }, label = { Text(Res.t(R.string.csv_6591668f91)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(body, { body = it }, label = { Text(Res.t(R.string.csv_2d711b09bd)) }, minLines = 5)
                }
            },
            confirmButton = { TextButton(enabled = !busy && filename.isNotBlank(), onClick = {
                busy = true
                coroutineScope.launch {
                    try {
                        val files = JsonObject().apply {
                            add(filename, JsonObject().apply { addProperty("content", body) })
                        }
                        val jo = JsonObject().apply {
                            addProperty("description", desc)
                            addProperty("public", false)
                            add("files", files)
                        }
                        Api.raw("/gists", "POST", jo.toString())
                        creatingGist = false; gistVersion++
                        Toast.makeText(ctx, Res.t(R.string.csv_929df9c422), Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(ctx, Res.t(R.string.dyn_d832132e6d, e.message), Toast.LENGTH_LONG).show()
                    } finally { busy = false }
                }
            }) { Text(if (busy) Res.t(R.string.csv_d156b373ad) else Res.t(R.string.csv_d9ac9228e8)) } },
            dismissButton = { TextButton({ if (!busy) creatingGist = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoMoreScreen(nav: NavController, owner: String, repo: String) {
    val ctx = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var branch by remember { mutableStateOf("main") }
    var dataVersion by remember { mutableStateOf(0) }
    var showLabel by remember { mutableStateOf(false) }
    var showMilestone by remember { mutableStateOf(false) }
    LaunchedEffect(owner, repo) {
        runCatching { Api.repo(owner, repo).default_branch }.getOrNull()?.takeIf { it.isNotBlank() }?.let { branch = it }
    }
    val base = "/repos/$owner/$repo"
    val features = listOf(
        MoreFeature(Res.t(R.string.csv_68c84066a5), Res.t(R.string.csv_0c722ba785),
            Icons.Filled.Article, {
                JsonObject().apply {
                    addProperty("status", Res.t(R.string.csv_fdd0360df6))
                    addProperty("url", "https://github.com/$owner/$repo/wiki")
                    addProperty("git_url", "https://github.com/$owner/$repo.wiki.git")
                }.toString()
            }, link = "https://github.com/$owner/$repo/wiki"),
        MoreFeature(Res.t(R.string.csv_3b9835e21c), Res.t(R.string.csv_4d635241a7), Icons.Filled.AccountTree, {
            val q = "query(\$owner:String!,\$repo:String!){repository(owner:\$owner,name:\$repo){projectsV2(first:30){totalCount nodes{id number title closed public shortDescription url}}}}"
            val body = JsonObject().apply {
                addProperty("query", q)
                add("variables", JsonObject().apply { addProperty("owner", owner); addProperty("repo", repo) })
            }.toString()
            Api.raw("/graphql", "POST", body)
        }, link = "https://github.com/$owner/$repo/projects",
            emptyText = Res.t(R.string.csv_fd115557c9),
            errorHint = Res.t(R.string.csv_f08f0213fb)),
        MoreFeature(Res.t(R.string.csv_5cc938c178), Res.t(R.string.csv_8c5fb0ba11), Icons.Filled.Storage, {
            packages()
        }, scope = Res.t(R.string.csv_80829c35b1),
            emptyText = Res.t(R.string.csv_c84a5547a3),
            errorHint = Res.t(R.string.csv_3cddd6bde5)),
        MoreFeature(Res.t(R.string.csv_8e04cdc38f), Res.t(R.string.csv_55d6fdc8f6), Icons.Filled.Web, {
            runCatching { Api.raw("$base/pages") }.getOrElse {
                JsonObject().apply {
                    addProperty("enabled", false)
                    addProperty("reason", Res.t(R.string.csv_e84c72f693))
                }.toString()
            }
        }, emptyText = Res.t(R.string.csv_ab29c3abb7),
            errorHint = Res.t(R.string.csv_227604fb47),
            actionLabel = Res.t(R.string.csv_9f50a9b8c2), action = {
            Api.raw("$base/pages/builds", "POST", "{}")
            Res.t(R.string.csv_a27cbd55dc)
        }, link = "https://github.com/$owner/$repo/settings/pages"),
        MoreFeature(Res.t(R.string.csv_97124c116f), Res.t(R.string.csv_45c1bc02d0), Icons.Filled.RocketLaunch, {
            Api.raw("$base/deployments", query = mapOf("per_page" to "20"))
        }, link = "https://github.com/$owner/$repo/deployments",
            emptyText = Res.t(R.string.csv_6506206117),
            errorHint = Res.t(R.string.csv_1da437c039)),
        MoreFeature(Res.t(R.string.csv_8bb26d08f2), Res.t(R.string.csv_a0b9dc8818), Icons.Filled.Dns, {
            Api.raw("$base/environments", query = mapOf("per_page" to "20"))
        }, link = "https://github.com/$owner/$repo/settings/environments",
            emptyText = Res.t(R.string.csv_e125a457c7),
            errorHint = Res.t(R.string.csv_eeaa85566b)),
        MoreFeature(Res.t(R.string.csv_8f478b1aaa), Res.t(R.string.csv_6a27cc6a6f), Icons.Filled.Security, {
            val protection = runCatching { Api.raw("$base/branches/${Api.enc(branch)}/protection") }.getOrElse {
                JsonObject().apply { addProperty("error", it.message ?: "读取失败") }.toString()
            }
            val rulesets = runCatching { Api.raw("$base/rulesets", query = mapOf("per_page" to "20")) }.getOrElse { "[]" }
            JsonObject().apply {
                add("branch", JsonObject().apply { addProperty("name", branch) })
                add("protection", JsonParser.parseString(protection))
                add("rulesets", JsonParser.parseString(rulesets))
            }.toString()
        }, link = "https://github.com/$owner/$repo/settings/branches",
            emptyText = Res.t(R.string.csv_feb5b96d0d),
            errorHint = Res.t(R.string.csv_eb94ec8f5f)),
        MoreFeature(Res.t(R.string.csv_94a491a08e), Res.t(R.string.csv_a77d966c3f), Icons.Filled.BugReport, {
            val alerts = runCatching { Api.raw("$base/dependabot/alerts", query = mapOf("state" to "open", "per_page" to "20")) }
                .getOrElse {
                    val msg = it.message?.replace('"', '\'') ?: "读取失败"
                    JsonObject().apply { addProperty("dependabot_error", msg) }.toString()
                }
            val advisories = runCatching { Api.raw("/advisories", query = mapOf("per_page" to "10")) }.getOrElse { "[]" }
            JsonObject().apply { add("dependabot_alerts", JsonParser.parseString(alerts)); add("advisories", JsonParser.parseString(advisories)) }.toString()
        }, link = "https://github.com/$owner/$repo/security",
            emptyText = Res.t(R.string.csv_78913e58a5),
            errorHint = Res.t(R.string.csv_74d9a8e4a4)),
        MoreFeature(Res.t(R.string.csv_bcf6ea554f), Res.t(R.string.csv_f2e1952530), Icons.Filled.CheckCircle, {
            val checks = runCatching { Api.raw("$base/commits/${Api.enc(branch)}/check-runs", query = mapOf("per_page" to "20")) }.getOrElse { "{}" }
            val status = runCatching { Api.raw("$base/commits/${Api.enc(branch)}/status") }.getOrElse { "{}" }
            JsonObject().apply { add("check_runs", JsonParser.parseString(checks)); add("combined_status", JsonParser.parseString(status)) }.toString()
        }, link = "https://github.com/$owner/$repo/actions",
            emptyText = Res.t(R.string.csv_290d73143e),
            errorHint = Res.t(R.string.csv_92095dc841)),
        MoreFeature(Res.t(R.string.csv_a83a0059c0), Res.t(R.string.csv_5ece3cfde1), Icons.Filled.Label, {
            Api.raw("$base/labels", query = mapOf("per_page" to "50"))
        }, link = "https://github.com/$owner/$repo/labels",
            emptyText = Res.t(R.string.csv_287629e0a8),
            errorHint = Res.t(R.string.csv_82ac683e31)),
        MoreFeature(Res.t(R.string.csv_380abfb808), Res.t(R.string.csv_2ee0e0b986), Icons.Filled.Flag, {
            Api.raw("$base/milestones", query = mapOf("state" to "all", "per_page" to "20"))
        }, link = "https://github.com/$owner/$repo/milestones",
            emptyText = Res.t(R.string.csv_79af439920),
            errorHint = Res.t(R.string.csv_cf4c9d303c)),
        MoreFeature(Res.t(R.string.csv_42ebc6f9a1), Res.t(R.string.csv_25fc33d913), Icons.Filled.RateReview, {
            prReviews(owner, repo)
        }, link = "https://github.com/$owner/$repo/pulls",
            emptyText = Res.t(R.string.csv_4af6046da3),
            errorHint = Res.t(R.string.csv_66c2020081)),
        MoreFeature(Res.t(R.string.csv_2799abc2f2), Res.t(R.string.csv_23ab206e0c), Icons.Filled.EmojiEmotions, {
            reactions(owner, repo)
        }, link = "https://github.com/$owner/$repo/issues",
            emptyText = Res.t(R.string.csv_ff5f24ff7e),
            errorHint = Res.t(R.string.csv_40b692f9c7)),
        MoreFeature(Res.t(R.string.csv_b60b80775e), Res.t(R.string.csv_1bc4dfc41e), Icons.Filled.Traffic, {
            val views = runCatching { Api.raw("$base/traffic/views") }.getOrElse { "{}" }
            val clones = runCatching { Api.raw("$base/traffic/clones") }.getOrElse { "{}" }
            val paths = runCatching { Api.raw("$base/traffic/popular/paths") }.getOrElse { "[]" }
            val refs = runCatching { Api.raw("$base/traffic/popular/referrers") }.getOrElse { "[]" }
            JsonObject().apply {
                add("views", JsonParser.parseString(views)); add("clones", JsonParser.parseString(clones))
                add("popular_paths", JsonParser.parseString(paths)); add("referrers", JsonParser.parseString(refs))
            }.toString()
        }, link = "https://github.com/$owner/$repo/graphs/traffic",
            emptyText = Res.t(R.string.csv_9f73d735be),
            errorHint = Res.t(R.string.csv_a7ae02a150))
    )
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Column { Text(Res.t(R.string.dyn_ee919c5026, owner, repo), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(Res.t(R.string.csv_7065eaf9d3), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                navigationIcon = { IconButton({ nav.popBackStackSafe() }) { Icon(Icons.Filled.ArrowBack, Res.t(R.string.csv_5f411223ca)) } },
                actions = { IconButton({ openExternalBrowser(ctx, "https://github.com/$owner/$repo") }) { Icon(Icons.Filled.OpenInNew, Res.t(R.string.csv_912302cb02)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
            )
        }
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Text(Res.t(R.string.dyn_161cb6ca1c, owner, repo),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showLabel = true }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Icon(Icons.Filled.Label, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(Res.t(R.string.csv_ef17979507), fontSize = 11.sp)
                    }
                    OutlinedButton(onClick = { showMilestone = true }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                        Icon(Icons.Filled.Flag, null, Modifier.size(15.dp)); Spacer(Modifier.width(4.dp)); Text(Res.t(R.string.csv_fdf2745e78), fontSize = 11.sp)
                    }
                }
            }
            items(features, key = { it.link ?: it.title }) { f -> MoreCard(f, dataVersion) }
        }
    }
    if (showLabel) {
        var lname by remember { mutableStateOf("") }
        var lcolor by remember { mutableStateOf("1f6feb") }
        var ldesc by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) showLabel = false },
            title = { Text(Res.t(R.string.csv_ef17979507), fontSize = 15.sp) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(lname, { lname = it }, label = { Text(Res.t(R.string.csv_d7ec2d3fea)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(lcolor, { lcolor = it }, label = { Text(Res.t(R.string.csv_9d49737025)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(ldesc, { ldesc = it }, label = { Text(Res.t(R.string.csv_e83db65e83)) }, singleLine = true)
                }
            },
            confirmButton = { TextButton(enabled = !busy && lname.isNotBlank(), onClick = {
                busy = true
                coroutineScope.launch {
                    try {
                        Api.createLabel(owner, repo, lname.trim(), lcolor.trim(), ldesc.trim())
                        showLabel = false; dataVersion++
                        Toast.makeText(ctx, Res.t(R.string.csv_e1b1fe7995), Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) { Toast.makeText(ctx, Res.t(R.string.dyn_d832132e6d, e.message), Toast.LENGTH_LONG).show() }
                    finally { busy = false }
                }
            }) { Text(if (busy) Res.t(R.string.csv_d156b373ad) else Res.t(R.string.csv_d9ac9228e8)) } },
            dismissButton = { TextButton({ if (!busy) showLabel = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
    if (showMilestone) {
        var mtitle by remember { mutableStateOf("") }
        var mdesc by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!busy) showMilestone = false },
            title = { Text(Res.t(R.string.csv_fdf2745e78), fontSize = 15.sp) },
            text = {
                Column {
                    OutlinedTextField(mtitle, { mtitle = it }, label = { Text(Res.t(R.string.csv_32c65d8d74)) }, singleLine = true)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(mdesc, { mdesc = it }, label = { Text(Res.t(R.string.csv_e83db65e83)) }, minLines = 3)
                }
            },
            confirmButton = { TextButton(enabled = !busy && mtitle.isNotBlank(), onClick = {
                busy = true
                coroutineScope.launch {
                    try {
                        Api.createMilestone(owner, repo, mtitle.trim(), mdesc.trim())
                        showMilestone = false; dataVersion++
                        Toast.makeText(ctx, Res.t(R.string.csv_4e622813cc), Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) { Toast.makeText(ctx, Res.t(R.string.dyn_d832132e6d, e.message), Toast.LENGTH_LONG).show() }
                    finally { busy = false }
                }
            }) { Text(if (busy) Res.t(R.string.csv_d156b373ad) else Res.t(R.string.csv_d9ac9228e8)) } },
            dismissButton = { TextButton({ if (!busy) showMilestone = false }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }
}

private suspend fun packages(): String {
    val out = JsonArray()
    var lastError: String? = null
    listOf("container", "npm", "maven", "rubygems", "nuget").forEach { type ->
        runCatching { Api.raw("/user/packages", query = mapOf("package_type" to type, "per_page" to "10")) }
            .onFailure { lastError = it.message }
            .getOrNull()?.let { raw ->
                runCatching { JsonParser.parseString(raw).asJsonArray }.getOrNull()?.forEach { el ->
                    val o = el.asJsonObject.deepCopy()
                    o.addProperty("package_type", type)
                    out.add(o)
                }
            }
    }
    if (out.size() == 0 && lastError != null) {
        return JsonObject().apply { addProperty("packages_error", lastError) }.toString()
    }
    return out.toString()
}

private suspend fun orgsTeams(): String {
    val orgs = JsonParser.parseString(Api.raw("/user/orgs", query = mapOf("per_page" to "20"))).asJsonArray
    val out = JsonArray()
    orgs.forEach { el ->
        val o = el.asJsonObject
        val login = o.get("login")?.asString ?: return@forEach
        val item = o.deepCopy()
        val teams = runCatching { Api.raw("/orgs/${Api.enc(login)}/teams", query = mapOf("per_page" to "20")) }
            .getOrElse { "[]" }
        item.add("teams", JsonParser.parseString(teams))
        out.add(item)
    }
    return out.toString()
}

private suspend fun prReviews(owner: String, repo: String): String {
    val prs = JsonParser.parseString(Api.raw("/repos/$owner/$repo/pulls",
        query = mapOf("state" to "open", "per_page" to "3", "sort" to "updated"))).asJsonArray
    val out = JsonArray()
    prs.forEach { el ->
        val p = el.asJsonObject
        val n = p.get("number")?.asInt ?: return@forEach
        val item = p.deepCopy()
        val reviews = runCatching {
            Api.raw("/repos/$owner/$repo/pulls/$n/reviews", query = mapOf("per_page" to "20"))
        }.getOrElse { "[]" }
        item.add("reviews", JsonParser.parseString(reviews))
        out.add(item)
    }
    return out.toString()
}

private suspend fun reactions(owner: String, repo: String): String {
    val issues = JsonParser.parseString(Api.raw("/repos/$owner/$repo/issues",
        query = mapOf("state" to "all", "per_page" to "3", "sort" to "updated"))).asJsonArray
    val out = JsonArray()
    issues.forEach { el ->
        val i = el.asJsonObject
        val n = i.get("number")?.asInt ?: return@forEach
        val item = i.deepCopy()
        val r = runCatching {
            Api.raw("/repos/$owner/$repo/issues/$n/reactions", query = mapOf("per_page" to "20"),
                accept = "application/vnd.github.squirrel-girl+json")
        }.getOrElse { "[]" }
        item.add("reactions", JsonParser.parseString(r))
        out.add(item)
    }
    return out.toString()
}

@Composable
private fun MoreCard(f: MoreFeature, refresh: Int = 0) {
    val ctx = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    // key 用固定链接而不是标题：切语言后标题会变，链接不会，缓存才对得上。
    val cacheKey = f.link ?: f.actionLabel ?: f.title
    var open by rememberSaveable(cacheKey) { mutableStateOf(UiCache.moreOpen[cacheKey] == true) }
    var busy by remember { mutableStateOf(false) }
    var text by remember(cacheKey) { mutableStateOf(UiCache.moreText[cacheKey]) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(open, cacheKey) { UiCache.moreOpen[cacheKey] = open }
    var actionBusy by remember { mutableStateOf(false) }
    suspend fun load() {
        busy = true; error = null
        try { text = f.load().also { UiCache.moreText[cacheKey] = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { error = e.message }
        finally { busy = false }
    }
    LaunchedEffect(open, refresh) { if (open && (text == null || refresh > 0)) load() }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(f.icon, null, Modifier.size(20.dp), tint = GH.blue)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(f.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(f.scope, fontSize = 9.sp, color = if (f.scope == Res.t(R.string.csv_80829c35b1)) GH.purple else GH.blue,
                            modifier = Modifier.background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f), RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 1.dp))
                    }
                    Text(f.desc, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (open) 3 else 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, null, Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (open) {
                Divider1()
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    f.note?.let { Text(it, fontSize = 10.sp, color = GH.yellow) }
                    when {
                        busy -> LoadingBox()
                        error != null -> Column {
                            Text(Res.t(R.string.dyn_1af85e5459, error), fontSize = 11.sp, color = GH.red)
                            Text(f.errorHint ?: Res.t(R.string.csv_e85e2c6219),
                                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton({ coroutineScope.launch { load() } }) {
                                Text(Res.t(R.string.csv_132c5cdcce), fontSize = 11.sp)
                            }
                        }
                        text != null -> JsonBlock(text!!, f.emptyText, webOnly = true)
                    }
                    if (f.actionLabel != null && f.action != null) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(enabled = !actionBusy, onClick = {
                            actionBusy = true
                            coroutineScope.launch {
                                try {
                                    val msg = f.action.invoke() ?: Res.t(R.string.csv_f86c0ce250)
                                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                                    text = null; error = null; load()
                                } catch (e: Exception) {
                                    Toast.makeText(ctx, Res.t(R.string.dyn_83acaecf63, e.message), Toast.LENGTH_LONG).show()
                                } finally { actionBusy = false }
                            }
                        }) { Text(if (actionBusy) Res.t(R.string.csv_cf978c0252) else f.actionLabel, fontSize = 11.sp) }
                    }
                    if (f.link != null) {
                        TextButton({ openExternalBrowser(ctx, f.link) }) {
                            Icon(Icons.Filled.OpenInNew, null, Modifier.size(14.dp)); Spacer(Modifier.width(4.dp)); Text(Res.t(R.string.csv_4758605fb3), fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JsonBlock(raw: String, emptyText: String, webOnly: Boolean = false) {
    val ctx = LocalContext.current
    val el = remember(raw) { runCatching { JsonParser.parseString(raw) }.getOrNull() }
    if (el == null) {
        Text(raw.take(2000), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    if (el.isJsonArray) {
        val arr = el.asJsonArray
        if (arr.size() == 0) { Text(emptyText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant); return }
        Text(Res.t(R.string.dyn_4a7d84c725, arr.size()), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.fillMaxWidth()) {
            arr.take(25).forEach { item ->
                val o = item.takeIf { it.isJsonObject }?.asJsonObject
                if (o == null) Text(pretty(item).take(300), fontSize = 11.sp, modifier = Modifier.padding(vertical = 3.dp))
                else {
                    val title = firstOf(o, "full_name", "name", "title", "tag_name", "login",
                        "ghsa_id", "cve_id", "path", "number", "id", "summary")
                    val sub = subtitle(o)
                    val url = firstOf(o, "html_url", "url", "download_url")
                    Column(Modifier.fillMaxWidth().clickable {
                        url?.let { if (webOnly) WebViewActivity.open(ctx, it) else openUrl(ctx, it) }
                    }.padding(vertical = 4.dp)) {
                        Text(title ?: Res.t(R.string.csv_c59c58e97a), fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (sub.isNotBlank()) Text(sub, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    Divider1()
                }
            }
            if (arr.size() > 25) Text(Res.t(R.string.csv_6b0695c4bf), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else if (el.isJsonObject) {
        val o = el.asJsonObject
        if (jsonEffectivelyEmpty(o)) {
            Text(emptyText, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            return
        }
        Column(Modifier.fillMaxWidth()) {
            o.entrySet().take(40).forEach { (k, v) ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                    Text(k, fontSize = 10.sp, color = GH.blue, modifier = Modifier.width(110.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(pretty(v).take(500), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                }
            }
        }
    } else {
        Text(pretty(el), fontSize = 11.sp)
    }
    Row(Modifier.fillMaxWidth()) {
        TextButton({
            val cm = ctx.getSystemService(ClipboardManager::class.java)
            cm?.setPrimaryClip(ClipData.newPlainText("JSON", raw))
            Toast.makeText(ctx, Res.t(R.string.csv_5420d70320), Toast.LENGTH_SHORT).show()
        }) { Text(Res.t(R.string.csv_ed5726c627), fontSize = 10.sp) }
    }
}

private fun jsonEffectivelyEmpty(el: JsonElement): Boolean {
    if (el.isJsonNull) return true
    if (el.isJsonArray) return el.asJsonArray.size() == 0
    if (!el.isJsonObject) return el.asString.isBlank()
    val o = el.asJsonObject
    if (o.entrySet().isEmpty()) return true
    val interesting = o.entrySet().filter { (k, _) -> k !in setOf("clientMutationId", "message", "note", "url", "html_url") }
    if (interesting.isEmpty()) return false
    return interesting.all { (_, v) ->
        (v.isJsonArray && v.asJsonArray.size() == 0) ||
        (v.isJsonObject && jsonEffectivelyEmpty(v)) ||
        (v.isJsonPrimitive && (v.asString.isBlank() || v.asString == "0" || v.asString == "false"))
    }
}

private fun firstOf(o: JsonObject, vararg keys: String): String? {
    keys.forEach { k -> o.get(k)?.takeIf { !it.isJsonNull }?.let { v ->
        if (v.isJsonPrimitive) return v.asString
    } }
    return null
}

private fun pretty(v: JsonElement): String = when {
    v.isJsonNull -> "null"
    v.isJsonPrimitive -> v.asString
    v.isJsonArray -> Res.t(R.string.dyn_8671f49756, v.asJsonArray.size())
    v.isJsonObject -> v.asJsonObject.entrySet().take(5).joinToString(" · ") { "${it.key}=${pretty(it.value).take(60)}" }
    else -> v.toString()
}

private fun subtitle(o: JsonObject): String {
    val parts = ArrayList<String>()
    firstOf(o, "summary", "description", "body", "message", "shortDescription")?.takeIf { it.isNotBlank() }?.let { parts.add(it.replace("\n", " ").take(120)) }
    firstOf(o, "state", "status", "conclusion", "draft")?.let { parts.add(it) }
    firstOf(o, "stargazers_count", "download_count", "size", "open_issues_count")?.let { parts.add(it) }
    o.get("reviews")?.takeIf { it.isJsonArray }?.let { parts.add(Res.t(R.string.dyn_eba346be37, it.asJsonArray.size())) }
    o.get("requested_reviewers")?.takeIf { it.isJsonArray }?.let { parts.add(Res.t(R.string.dyn_6b18c88b57, it.asJsonArray.size())) }
    o.get("teams")?.takeIf { it.isJsonArray }?.let { parts.add(Res.t(R.string.dyn_733f28dbbb, it.asJsonArray.size())) }
    return parts.joinToString(" · ")
}
