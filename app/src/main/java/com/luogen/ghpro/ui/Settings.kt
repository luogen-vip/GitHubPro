package com.luogen.ghpro.ui

import android.widget.Toast

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import androidx.compose.ui.res.stringResource
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.AppLocales
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.NetPrompts
import com.luogen.ghpro.data.TranslateApi
import com.luogen.ghpro.download.Downloader
import com.luogen.ghpro.sync.CrashReporter
import com.luogen.ghpro.sync.WatchService
import com.luogen.ghpro.util.BootHelp
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(nav: NavController, onThemeChange: () -> Unit, onLanguageChange: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val profileVer by Bus.statusPoke.collectAsState()
    var mirrorOn by remember { mutableStateOf(Cfg.useMirror) }
    var mt by remember { mutableStateOf(Cfg.multiThread) }
    var threads by remember { mutableStateOf(Cfg.downThreads) }
    var poll by remember { mutableStateOf(Cfg.pollSeconds) }
    var notify by remember { mutableStateOf(Cfg.notifyEnabled) }
    var notifAutoClear by remember { mutableStateOf(Cfg.notifAutoClearHours) }
    var auto by remember { mutableStateOf(Cfg.autoRefresh) }
    var mobileDlWarn by remember { mutableStateOf(Cfg.mobileDownloadWarn) }
    // 电池优化白名单状态：用户可能在本页停留时去系统里点了允许，回来要能看到变化
    var ignoreOn by remember { mutableStateOf(BootHelp.ignoringBattery(ctx)) }
    LaunchedEffect(Unit) {
        while (isActive) {
            ignoreOn = BootHelp.ignoringBattery(ctx)
            delay(2000L)
        }
    }
    // Cfg 的 getter 读的是 SharedPreferences，不是 Compose 状态；
    // 直接传 Cfg.crashUpload 时点完开关不会重组，界面要等别的开关刷新才变，所以这里必须用局部状态。
    var crashUploadOn by remember { mutableStateOf(Cfg.crashUpload) }
    var mobileBrowseWarn by remember { mutableStateOf(Cfg.mobileBrowseWarn) }
    // 网络弹窗里勾「以后不再提醒」会直接改 Cfg；设置页当时就停在原地，必须立刻跟着变，
    // 否则开关还显示开着，要退出页面重进才刷新。
    val mobileWarnTick by Bus.mobileWarnPoke.collectAsState()
    LaunchedEffect(mobileWarnTick) {
        mobileDlWarn = Cfg.mobileDownloadWarn
        mobileBrowseWarn = Cfg.mobileBrowseWarn
    }
    var theme by remember { mutableStateOf(Cfg.themeMode) }
    var transAuto by remember { mutableStateOf(Cfg.translateAuto) }
    var transTarget by remember { mutableStateOf(Cfg.translateTarget) }
    var testingTrans by remember { mutableStateOf(false) }
    var pendingTransConsent by remember { mutableStateOf(false) }
    var mirrors by remember { mutableStateOf(Cfg.mirrors.toList()) }
    // watchRepos 是 StringSet，本身没有顺序；展示时按本地记录的订阅时间倒序，
    // 新添加 / 新建的仓库自然排在最上面，没有时间戳的老条目按名称排到后面。
    var watch by remember { mutableStateOf(Cfg.watchRepos.toList()) }
    val watchTimesNow = remember(watch) { Cfg.watchTimes }
    var accountsTick by remember { mutableStateOf(0) }
    // 删除已保存账号不可撤回（要重新登录才能加回来），先确认
    var confirmDelAccount by remember { mutableStateOf<String?>(null) }
    var newMirror by remember { mutableStateOf("") }
    var newWatch by remember { mutableStateOf("") }
    var muteTick by remember { mutableStateOf(0) }
    var showRepoPicker by remember { mutableStateOf(false) }
    var pickerMine by remember { mutableStateOf<List<com.luogen.ghpro.data.Repo>>(emptyList()) }
    var pickerStar by remember { mutableStateOf<List<com.luogen.ghpro.data.Repo>>(emptyList()) }
    var pickerLoading by remember { mutableStateOf(false) }
    var previewRepos by remember { mutableStateOf<List<com.luogen.ghpro.data.Repo>>(emptyList()) }
    var previewLoading by remember { mutableStateOf(false) }
    var watching by remember { mutableStateOf(Cfg.watchEnabled) }
    var rate by remember { mutableStateOf<String?>(null) }
    var mirrorProbe by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var probing by remember { mutableStateOf(false) }
    var rateLoading by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (isActive) {
            rateLoading = rate == null
            rate = try {
                val r = Api.rateLimit().resources?.core
                val resetText = r?.reset?.let { fullTimeCn(java.time.Instant.ofEpochSecond(it).toString()) } ?: "-"
                Res.t(R.string.rate_limit_text, r?.remaining ?: "-", r?.limit ?: "-", resetText, clockCn())
            } catch (e: Exception) { Res.t(R.string.dyn_907594da0d, e.message) }
            rateLoading = false
            delay(8_000L)
        }
    }
    var safe by remember { mutableStateOf(Cfg.safeMode) }
    var crash by remember { mutableStateOf(CrashReporter.lastCrash(ctx)) }
    var crashHistory by remember { mutableStateOf(CrashReporter.history(ctx)) }
    var crashMsg by remember { mutableStateOf<String?>(null) }
    var uploading by remember { mutableStateOf(false) }
    var showCrash by remember { mutableStateOf(false) }
    var showCrashHistory by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        watching = WatchService.running.value
        // 服务被系统回收或自行结束时，开关要跟着翻回关，不能一直显示"开"却没人监听。
        WatchService.running.collect { watching = it }
    }

    // 我的状态由 MainActivity 的前台监听统一同步；这里不再单独轮询，避免多个请求互相覆盖。

    // 重装后监听列表为空时，自动把你的仓库 + 已 Star 的仓库补进来（只补一次，删掉不会复活）。
    LaunchedEffect(Unit) {
        if (watch.isNotEmpty() || Cfg.token.isNullOrBlank()) return@LaunchedEffect
        val names = ArrayList<String>()
        var p = 1
        while (p <= 3) {
            val pg = runCatching { Api.myRepos(p, 100) }.getOrNull() ?: break
            names.addAll(pg.items.map { it.full_name })
            if (!pg.hasNext) break
            p++
        }
        p = 1
        while (p <= 3) {
            val pg = runCatching { Api.starred(p) }.getOrNull() ?: break
            names.addAll(pg.items.map { it.full_name })
            if (!pg.hasNext) break
            p++
        }
        Cfg.seedWatchRepos(names)
        watch = Cfg.watchRepos.toList()
        muteTick++
    }

    // 输入框实时预览：只输用户名列出其全部仓库；输 owner/repo 定位到具体仓库。
    LaunchedEffect(newWatch) {
        val q = newWatch.trim().trimEnd('/').removePrefix("@")
        if (q.isBlank()) { previewRepos = emptyList(); previewLoading = false; return@LaunchedEffect }
        previewLoading = true
        delay(300)
        runCatching {
            if (q.contains("/")) {
                val o = q.substringBefore('/').trim()
                val r = q.substringAfter('/').trim()
                if (o.isBlank() || r.isBlank()) emptyList() else listOf(Api.repo(o, r))
            } else {
                Api.userRepos(q, 1, 30).items
            }
        }.onSuccess { previewRepos = it }.onFailure { previewRepos = emptyList() }
        previewLoading = false
    }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        item {
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.settings_title), fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 10.dp))
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Avatar(remember(profileVer) { Cfg.avatar }, 46)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(Cfg.userName ?: Cfg.login ?: stringResource(R.string.not_logged_in), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("@" + (Cfg.login ?: ""), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(if (Cfg.token.isNullOrBlank()) stringResource(R.string.not_logged_in) else stringResource(R.string.token_saved), fontSize = 11.sp, color = GH.green)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(onClick = {
                        Cfg.logoutPreservingSettings()
                        // 退出后必须停掉后台通知轮询：否则它还拿着刚清掉的令牌继续请求，
                        // 登录页/新账号下会冒出上一个账号的通知。
                        WatchService.stop(ctx)
                        UiCache.invalidateAccountScoped()
                        Bus.statusChanged()
                        accountsTick++
                        nav.navigate("login") { popUpTo("home") { inclusive = true } }
                    }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.logout), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            val accs = remember(accountsTick) { Cfg.accounts }
            if (accs.isNotEmpty()) {
                Column(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                    Text(stringResource(R.string.accounts_title, accs.size), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    accs.forEach { a ->
                        val isCurrent = Cfg.login?.equals(a.login, ignoreCase = true) == true
                        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Avatar(a.avatar, 30, name = a.login)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("@" + a.login, fontSize = 13.sp, maxLines = 1)
                                a.name?.takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                            }
                            if (isCurrent) {
                                Text(stringResource(R.string.account_current), fontSize = 11.sp, color = GH.green)
                            } else {
                                TextButton(onClick = {
                                    Cfg.switchAccount(a.login)
                                    UiCache.invalidateAccountScoped()
                                    Bus.statusChanged()
                                    accountsTick++
                                    Toast.makeText(ctx, Res.t(R.string.account_switched, a.login), Toast.LENGTH_SHORT).show()
                                }) { Text(stringResource(R.string.account_switch), fontSize = 11.sp) }
                            }
                            IconButton(onClick = { confirmDelAccount = a.login }) {
                                Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red)
                            }
                        }
                    }
                }
            }
            OutlinedButton(onClick = { nav.navigate("login") }) {
                Text(stringResource(R.string.account_add), fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
        }

        item { MyStatusCard(); Spacer(Modifier.height(10.dp)) }
        item { AvatarCard(); Spacer(Modifier.height(14.dp)) }

        item {
            SectionTitle(stringResource(R.string.section_translation))
            SwitchRow(stringResource(R.string.auto_translate), transAuto) {
                if (it && !Cfg.translateConsent) {
                    // 首次开启：先弹第三方数据外发确认，确认后再真正打开。
                    pendingTransConsent = true
                } else {
                    transAuto = it
                    Cfg.translateAuto = it
                    if (it) {
                        AppLocales.translateCodeFor(Cfg.language)?.let { code ->
                            transTarget = code
                            Cfg.translateTarget = code
                        }
                    }
                }
            }
            Text(stringResource(R.string.translate_to), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp, bottom = 3.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TranslateApi.langs.forEach { lang ->
                    FilterChip(selected = transTarget == lang.code, onClick = {
                        transTarget = lang.code
                        Cfg.translateTarget = lang.code
                    }, label = { Text(lang.label, fontSize = 11.sp) })
                }
            }
            Text(stringResource(R.string.translation_note),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.translation_provider),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(enabled = !testingTrans, onClick = {
                    testingTrans = true
                    scope.launch {
                        try {
                            val r = TranslateApi.translate("Hello, this is a translation test.", transTarget)
                            Toast.makeText(ctx, Res.t(R.string.dyn_b38bb1e5c2, r.provider, r.text.take(60)), Toast.LENGTH_LONG).show()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, Res.t(R.string.dyn_c1f68f36ef, e.message), Toast.LENGTH_LONG).show()
                        }
                        testingTrans = false
                    }
                }) { Text(if (testingTrans) stringResource(R.string.testing_translation_busy) else stringResource(R.string.testing_translation), fontSize = 12.sp) }
            }
            Spacer(Modifier.height(12.dp))
        }

        item {
            SectionTitle(stringResource(R.string.section_sync_notify))
            SwitchRow(stringResource(R.string.auto_refresh), auto) { auto = it; Cfg.autoRefresh = it }
            SwitchRow(stringResource(R.string.notify_status), notify) { notify = it; Cfg.notifyEnabled = it }
            Text(stringResource(R.string.auto_clear_notifications), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(0 to stringResource(R.string.clear_off), 24 to stringResource(R.string.days_1), 72 to stringResource(R.string.days_3), 168 to stringResource(R.string.days_7), 720 to stringResource(R.string.days_30)).forEach { (h, label) ->
                    FilterChip(
                        selected = notifAutoClear == h,
                        onClick = {
                            notifAutoClear = h
                            Cfg.notifAutoClearHours = h
                            // 打开通知页时立即按新规则 prune；通知页若正在后台保留也会被 tick 刷新。
                            Bus.poke()
                        },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
            Text(stringResource(R.string.auto_clear_note),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            SwitchRow(stringResource(R.string.crash_upload_switch), crashUploadOn) { crashUploadOn = it; Cfg.crashUpload = it }
            Text(stringResource(R.string.crash_upload_note), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            SwitchRow(stringResource(R.string.mobile_download_confirm), mobileDlWarn) { mobileDlWarn = it; Cfg.mobileDownloadWarn = it }
            SwitchRow(stringResource(R.string.mobile_browse_warn), mobileBrowseWarn) {
                mobileBrowseWarn = it; Cfg.mobileBrowseWarn = it
                // 之前因为“不再提醒”被关掉、现在重新打开时，不能等下次冷启动才提醒：
                // 如果此刻正走流量，马上补一次提示。
                if (it) NetPrompts.checkBrowse(ctx)
            }
            SliderRow(stringResource(R.string.watch_interval), poll, 1f..120f, stringResource(R.string.seconds).let { s -> "$poll $s" }) {
                poll = it; Cfg.pollSeconds = it
            }
            SwitchRow(stringResource(R.string.background_watch), watching) {
                watching = it
                Cfg.watchEnabled = it
                if (it) {
                    WatchService.start(ctx)
                    // 个别机型会把启动前台服务的请求静默吞掉：确认真起来了，没起来就补发，
                    // 不能让用户只能杀进程重进 App 才恢复监听。
                    scope.launch {
                        repeat(2) {
                            delay(700L)
                            if (!WatchService.running.value) WatchService.start(ctx)
                        }
                    }
                } else WatchService.stop(ctx)
            }
            // 开机自启动与后台保护：本 App 已带 BOOT_COMPLETED 接收器（重启/更新后自己恢复监听），
            // 但国产系统还会再拦一层，所以这里把状态摊开并给系统入口，不吹牛说已经绝对保活。
            Text(stringResource(R.string.boot_title), fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 8.dp))
            Text(stringResource(R.string.boot_note), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { BootHelp.requestIgnoreBattery(ctx) }, modifier = Modifier.weight(1f)) {
                    Text(
                        stringResource(if (ignoreOn) R.string.boot_battery_ok else R.string.boot_battery_need),
                        fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(onClick = { BootHelp.openAutoStart(ctx) }, modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.boot_rom_btn), fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(stringResource(R.string.boot_rom_tip), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 2.dp))
            // 自检：这一行是排查用的硬证据。重启后时间没变 = 系统没把开机广播送进来；
            // 时间变了却没有通知栏 = 广播到了但服务被拦，两种情况的修法完全不同。
            val seenAt = Cfg.bootSeenAt
            Text(
                if (seenAt <= 0L) stringResource(R.string.boot_never)
                else stringResource(
                    R.string.boot_last_seen,
                    java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                        .format(java.util.Date(seenAt))
                ),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp)
            )
            // 服务侧诊断：广播到了之后，到底是「请求没发出去」「服务没创建」还是「前台通知被拒」。
            // 这三条是排查"通知栏没有、监听也没有"最直接的证据，不用连电脑抓日志。
            run {
                val df = java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault())
                val never = stringResource(R.string.diag_never)
                val svcTxt = if (Cfg.watchSvcAt <= 0L) never else df.format(java.util.Date(Cfg.watchSvcAt))
                val pollTxt = if (Cfg.watchLastPoll <= 0L) never else df.format(java.util.Date(Cfg.watchLastPoll))
                val fgRaw = Cfg.watchFgState
                val fgTxt = when {
                    fgRaw == "ok" -> stringResource(R.string.diag_ok)
                    fgRaw.startsWith("fail: ") -> fgRaw.removePrefix("fail: ")
                    fgRaw.startsWith("start-fail: ") -> fgRaw.removePrefix("start-fail: ")
                    else -> never
                }
                Column(Modifier.padding(bottom = 6.dp)) {
                    Text(stringResource(R.string.diag_svc, svcTxt), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.diag_from,
                        when (Cfg.lastStartFrom) {
                            "boot" -> stringResource(R.string.from_boot)
                            "guard" -> stringResource(R.string.from_guard)
                            "app" -> stringResource(R.string.from_app)
                            else -> never
                        }), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.diag_boot_start,
                        when (Cfg.watchBootStart) {
                            "ok" -> stringResource(R.string.diag_ok)
                            "fail" -> stringResource(R.string.diag_fail)
                            else -> never
                        }), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.diag_fg, fgTxt), fontSize = 10.sp,
                        color = if (fgRaw == "ok") GH.green else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.diag_poll, pollTxt), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val notifOn = androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
                Text(
                    stringResource(if (notifOn) R.string.diag_notif_ok else R.string.diag_notif_off),
                    fontSize = 10.sp,
                    color = if (notifOn) MaterialTheme.colorScheme.onSurfaceVariant else GH.red,
                    modifier = Modifier
                        .padding(bottom = 6.dp)
                        .clickable(enabled = !notifOn) {
                            // 通知被关掉时：常驻通知和所有提醒都不会显示，看起来就是"完全没反应"
                            runCatching {
                                ctx.startActivity(
                                    android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.watch_repos, watch.size), fontSize = 13.sp, modifier = Modifier.weight(1f))
            }
            if (watch.isEmpty()) Text(stringResource(R.string.watch_empty), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.watch_note),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp, bottom = 3.dp))
            watch.sortedWith(
                compareByDescending<String> { watchTimesNow[it] ?: 0L }.thenBy { it.lowercase() }
            ).forEach { w ->
                val muted = remember(w, muteTick) { Cfg.isRepoMuted(w) }
                Row(Modifier.fillMaxWidth()
                    .background(if (muted) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f) else Color.Transparent)
                    .padding(vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
                    // 名称与状态各占一行：状态词长短不再挤压仓库名（俄/德/泰语曾因此竖排成列）
                    Column(Modifier.weight(1f)) {
                        Text(w, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        // 当前真实状态直接写在行里，不靠会排队的 Toast
                        Text(if (muted) stringResource(R.string.muted) else stringResource(R.string.notifying), fontSize = 10.sp,
                            color = if (muted) GH.muted else GH.green, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = {
                        Cfg.setRepoMuted(w, !muted)
                        muteTick++          // 立刻重组，图标和文字同一帧切换
                    }) {
                        Icon(if (muted) Icons.Filled.NotificationsOff else Icons.Filled.Notifications,
                            if (muted) stringResource(R.string.muted) else stringResource(R.string.notifying),
                            Modifier.size(18.dp), tint = if (muted) GH.muted else GH.green)
                    }
                    IconButton(onClick = {
                        Cfg.markWatch(w, false); watch = Cfg.watchRepos.toList(); muteTick++
                    }) { Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newWatch, { newWatch = it }, Modifier.weight(1f),
                    label = { Text("owner/repo") }, singleLine = true)
                IconButton(onClick = {
                    val v = newWatch.trim().trimEnd('/').removePrefix("@")
                    if (!v.contains("/") || v.substringBefore("/").isBlank() || v.substringAfter("/").isBlank()) {
                        // 空输入 / 只写了半截：直接打开真实仓库选择器
                        showRepoPicker = true
                        return@IconButton
                    }
                    val owner = v.substringBefore('/').trim()
                    val repoName = v.substringAfter('/').trim()
                    scope.launch {
                        runCatching { Api.repo(owner, repoName) }.onSuccess { found ->
                            val canonical = found.full_name
                            Cfg.markWatch(canonical, true)
                            watch = Cfg.watchRepos.toList(); newWatch = ""; muteTick++
                            Toast.makeText(ctx, Res.t(R.string.watch_repo_added, canonical), Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(ctx, Res.t(R.string.watch_repo_not_found), Toast.LENGTH_LONG).show()
                        }
                    }
                }) { Icon(Icons.Filled.Add, stringResource(R.string.add_watch_repo), tint = GH.green) }
            }
            // 实时搜索预览：内联展示在输入框下方，不遮挡现有页面布局
            if (newWatch.trim().isNotEmpty()) {
                val onVariant = MaterialTheme.colorScheme.onSurfaceVariant
                Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    if (previewLoading) {
                        Text(stringResource(R.string.repo_preview_loading), fontSize = 11.sp, color = onVariant)
                    } else if (previewRepos.isEmpty()) {
                        Text(stringResource(R.string.repo_preview_empty), fontSize = 11.sp, color = onVariant)
                    } else {
                        previewRepos.take(8).forEach { r ->
                            val added = r.full_name in watch
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(r.owner?.avatar_url, 28, name = r.owner?.login ?: r.full_name.substringBefore("/"))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.full_name, fontSize = 12.sp, maxLines = 1)
                                    r.description?.let { Text(it, fontSize = 9.sp, color = onVariant, maxLines = 1) }
                                }
                                if (added) {
                                    Text(stringResource(R.string.repo_already_added), fontSize = 11.sp, color = GH.green)
                                } else {
                                    TextButton(onClick = {
                                        Cfg.markWatch(r.full_name, true)
                                        watch = Cfg.watchRepos.toList(); muteTick++
                                        Toast.makeText(ctx, Res.t(R.string.watch_repo_added, r.full_name), Toast.LENGTH_SHORT).show()
                                    }) {
                                        Icon(Icons.Filled.Add, null, Modifier.size(16.dp), tint = GH.green)
                                        Text(stringResource(R.string.repo_add), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text(Res.t(R.string.csv_430bb5a05c),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.height(14.dp))
        }

        item {
            SectionTitle(stringResource(R.string.section_mirror))
            SwitchRow(stringResource(R.string.enable_mirror), mirrorOn) { mirrorOn = it; Cfg.useMirror = it }
            SwitchRow(stringResource(R.string.multithread), mt) { mt = it; Cfg.multiThread = it }
            SliderRow(stringResource(R.string.thread_count), threads, 1f..128f, stringResource(R.string.thread_label, threads)) { threads = it; Cfg.downThreads = it }
            Text(stringResource(R.string.mirror_note),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Text(Res.t(R.string.csv_2b442d578b),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 6.dp))
            Row {
                TextButton(enabled = !probing, onClick = {
                    scope.launch {
                        probing = true
                        coroutineScope {
                            val deferreds = mirrors.map { m ->
                                async { m to Downloader.probeMirror(m) }
                            }
                            val res = HashMap<String, String>()
                            deferreds.awaitAll().forEach { (m, pair) ->
                                val (ok, detail) = pair
                                res[m] = (if (ok) "✓ " else "✗ ") + detail
                            }
                            mirrorProbe = HashMap(res)
                        }
                        probing = false
                    }
                }) { Text(if (probing) stringResource(R.string.probing) else stringResource(R.string.probe_mirrors), fontSize = 12.sp) }
            }
            mirrors.forEach { m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(m, fontSize = 12.sp)
                        mirrorProbe[m]?.let {
                            Text(it, fontSize = 9.sp, color = if (it.startsWith("✓")) GH.green else GH.red)
                        }
                    }
                    IconButton(onClick = {
                        val s = Cfg.mirrors; s.remove(m); Cfg.mirrors = s; mirrors = s.toList()
                    }) { Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(newMirror, { newMirror = it }, Modifier.weight(1f),
                    label = { Text(Res.t(R.string.csv_c63cd591bc)) }, singleLine = true)
                IconButton(onClick = {
                    if (newMirror.startsWith("http")) {
                        val s = Cfg.mirrors; s.add(newMirror.trim().let { if (it.endsWith("/")) it else "$it/" }); Cfg.mirrors = s
                        mirrors = s.toList(); newMirror = ""
                    }
                }) { Icon(Icons.Filled.Add, null, tint = GH.green) }
            }
            Row {
                TextButton(onClick = {
                    // 与现有镜像按去尾斜杠后去重合并，避免重复追加三条默认镜像。
                    val merged = Cfg.mirrors.map { it.trimEnd('/') }.toMutableSet()
                    Cfg.DEFAULT_MIRRORS.split("|").forEach { merged.add(it.trimEnd('/')) }
                    Cfg.mirrors = merged
                    mirrors = merged.toList()
                }) { Text(stringResource(R.string.restore_default_mirrors)) }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            SectionTitle(stringResource(R.string.section_diagnostics))
            val safeOnNote = stringResource(R.string.safe_on_note)
            val safeOffNote = stringResource(R.string.safe_off_note)
            SwitchRow(stringResource(R.string.safe_mode), safe) {
                safe = it; Cfg.safeMode = it
                crashMsg = if (it) safeOnNote else safeOffNote
            }
            Text(stringResource(R.string.safe_mode_note),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.crash_count), fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text("${Cfg.crashCount}", fontSize = 12.sp, color = if (Cfg.crashCount > 0) GH.red else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (crash == null) {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.last_crash_log), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.none), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.last_crash_log), fontSize = 13.sp, modifier = Modifier.weight(1f))
                    Text(if (uploading) Res.t(R.string.csv_e6ee3b75fd) else Res.t(R.string.dyn_a238a1fc3c, crash!!.length),
                        fontSize = 12.sp, color = GH.yellow,
                        modifier = Modifier.clickable { showCrash = true })
                }
                Row {
                    TextButton(onClick = {
                        scope.launch {
                            uploading = true; crashMsg = null
                            try {
                                val repo = Cfg.crashRepo
                                val parts = repo.split("/")
                                if (parts.size != 2) throw Exception(Res.t(R.string.csv_bb34257359))
                                val t = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.CHINA).format(java.util.Date())
                                Api.createIssue(parts[0], parts[1], Res.t(R.string.dyn_21d9f7d039, t),
                                    Res.t(R.string.csv_7ad6bc6895) + crash!!.take(15000) + "\n\u0060\u0060\u0060\n",
                                    listOf("bug"), null)
                                CrashReporter.clear(ctx)
                                crash = null
                                crashMsg = Res.t(R.string.dyn_d0a4fd99db, repo)
                            } catch (e: Exception) { crashMsg = Res.t(R.string.csv_46bb97164f) + e.message }
                            finally { uploading = false }
                        }
                    }) { Text(stringResource(R.string.upload_issues)) }
                    TextButton(onClick = {
                        CrashReporter.clear(ctx); crash = null; crashMsg = Res.t(R.string.csv_59462c814e)
                    }) { Text(stringResource(R.string.clear), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
            crashMsg?.let { Text(it, fontSize = 11.sp, color = GH.green, modifier = Modifier.padding(vertical = 2.dp)) }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                val historyCount = crashHistory?.split("===== 新崩溃 =====")?.count { it.isNotBlank() } ?: 0
                TextButton(enabled = crashHistory != null, onClick = { showCrashHistory = true }) {
                    Text(if (crashHistory == null) stringResource(R.string.none) else stringResource(R.string.history_logs, historyCount), fontSize = 11.sp)
                }
                if (crashHistory != null) TextButton(onClick = {
                    CrashReporter.clearHistory(ctx); crashHistory = null; crashMsg = Res.t(R.string.csv_a6252a25d1)
                }) { Text(stringResource(R.string.clear_history), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Text(Res.t(R.string.csv_d0f7486a9d),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
            Spacer(Modifier.height(14.dp))
        }

        item {
            SectionTitle(stringResource(R.string.section_appearance))
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.language), fontSize = 13.sp, modifier = Modifier.weight(1f))
                LanguagePicker(current = Cfg.language, onSelect = onLanguageChange)
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to stringResource(R.string.system_theme), 1 to stringResource(R.string.dark_theme), 2 to stringResource(R.string.light_theme)).forEach { (k, v) ->
                    FilterChip(selected = theme == k, onClick = { theme = k; Cfg.themeMode = k; onThemeChange() }, label = { Text(v) })
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            SectionTitle(stringResource(R.string.section_api_usage))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.remaining_quota), fontSize = 13.sp, modifier = Modifier.weight(1f))
                IconButton(onClick = {
                    scope.launch {
                        rateLoading = true
                        rate = try {
                            val r = Api.rateLimit().resources?.core
                            val resetText = r?.reset?.let { fullTimeCn(java.time.Instant.ofEpochSecond(it).toString()) } ?: "-"
                Res.t(R.string.rate_limit_text, r?.remaining ?: "-", r?.limit ?: "-", resetText, clockCn())
                        } catch (e: Exception) { Res.t(R.string.dyn_907594da0d, e.message) }
                        rateLoading = false
                    }
                }) { Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)) }
            }
            Text(if (rateLoading) stringResource(R.string.reading) else (rate ?: "-"), fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 14.sp,
                modifier = Modifier.fillMaxWidth().padding(top = 2.dp))
            Text(stringResource(R.string.api_note),
                fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.height(14.dp))
        }

        item {
            Spacer(Modifier.height(40.dp))
            Text(stringResource(R.string.app_version, appVersionName(ctx)), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.data_source), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(30.dp))
        }
    }
    if (showCrash && crash != null) CrashDialog(crash!!) { showCrash = false }
    if (showCrashHistory && crashHistory != null) CrashHistoryDialog(crashHistory!!) { showCrashHistory = false }
    confirmDelAccount?.let { login ->
        AlertDialog(
            onDismissRequest = { confirmDelAccount = null },
            title = { Text(Res.t(R.string.account_delete_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.account_delete_text, login), fontSize = 12.sp) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelAccount = null
                    Cfg.removeAccount(login)
                    UiCache.invalidateAccountScoped()
                    Bus.statusChanged()
                    accountsTick++
                    // 删掉最后一个账号后已无身份：回到登录页，不能还留在仓库/通知界面。
                    if (Cfg.token.isNullOrBlank()) {
                        WatchService.stop(ctx)
                        nav.navigate("login") { popUpTo("home") { inclusive = true } }
                    }
                }) { Text(Res.t(R.string.csv_631cd22018), color = GH.red) }
            },
            dismissButton = { TextButton({ confirmDelAccount = null }) { Text(Res.t(R.string.csv_625fb26b4b)) } }
        )
    }

    LaunchedEffect(showRepoPicker) {
        if (!showRepoPicker) return@LaunchedEffect
        pickerLoading = true
        runCatching { Api.myRepos(1, 100).items }.onSuccess { pickerMine = it }
        runCatching { Api.starred(1).items }.onSuccess { pickerStar = it }
        pickerLoading = false
    }

    if (showRepoPicker) {
        AlertDialog(
            onDismissRequest = { showRepoPicker = false },
            title = { Text(Res.t(R.string.csv_0df637b143), fontSize = 15.sp) },
            text = {
                Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState())) {
                    if (pickerLoading) LoadingBox(Res.t(R.string.csv_284b6a7715))
                    else {
                        val mine = pickerMine.filter { it.full_name !in watch }
                        val star = pickerStar.filter { it.full_name !in watch && it.full_name !in pickerMine.map { p -> p.full_name } }
                        Text(Res.t(R.string.dyn_1ac85650dd, mine.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (mine.isEmpty()) Text(Res.t(R.string.csv_2c009a73e4), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        mine.take(50).forEach { r ->
                            Row(Modifier.fillMaxWidth().clickable {
                                val s = Cfg.watchRepos; s.add(r.full_name); Cfg.watchRepos = s
                                watch = s.toList(); muteTick++
                            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(r.owner?.avatar_url, 24, name = r.owner?.login ?: r.full_name.substringBefore("/"))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.full_name, fontSize = 12.sp, maxLines = 1)
                                    r.description?.let { Text(it, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                                }
                                Icon(Icons.Filled.Add, Res.t(R.string.csv_b58c7549c0), Modifier.size(17.dp), tint = GH.green)
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text(Res.t(R.string.dyn_c3a4d4a313, star.size), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        if (star.isEmpty()) Text(Res.t(R.string.csv_d425ddd15c), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        star.take(50).forEach { r ->
                            Row(Modifier.fillMaxWidth().clickable {
                                val s = Cfg.watchRepos; s.add(r.full_name); Cfg.watchRepos = s
                                watch = s.toList(); muteTick++
                            }.padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Avatar(r.owner?.avatar_url, 24, name = r.owner?.login ?: r.full_name.substringBefore("/"))
                                Spacer(Modifier.width(8.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(r.full_name, fontSize = 12.sp, maxLines = 1)
                                    r.description?.let { Text(it, fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }
                                }
                                Icon(Icons.Filled.Add, Res.t(R.string.csv_b58c7549c0), Modifier.size(17.dp), tint = GH.green)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ showRepoPicker = false }) { Text(Res.t(R.string.csv_769d88e425)) } }
        )
    }

    if (pendingTransConsent) {
        AlertDialog(
            onDismissRequest = { pendingTransConsent = false },
            title = { Text(Res.t(R.string.trans_consent_title), fontSize = 15.sp) },
            text = { Text(Res.t(R.string.trans_consent_body), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) },
            confirmButton = { TextButton(onClick = {
                Cfg.translateConsent = true
                transAuto = true
                Cfg.translateAuto = true
                AppLocales.translateCodeFor(Cfg.language)?.let { code ->
                    transTarget = code; Cfg.translateTarget = code
                }
                pendingTransConsent = false
            }) { Text(Res.t(R.string.trans_consent_ok)) } },
            dismissButton = { TextButton(onClick = { pendingTransConsent = false }) { Text(Res.t(R.string.trans_consent_cancel)) } }
        )
    }
}

@Composable
fun CrashHistoryDialog(text: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(Res.t(R.string.csv_b15d91274e)) } },
        title = { Text(Res.t(R.string.csv_38a31c7e19), fontSize = 15.sp) },
        text = {
            Column(Modifier.heightIn(max = 440.dp)) {
                Text(text, fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.verticalScroll(rememberScrollState()))
            }
        }
    )
}

@Composable
fun CrashDialog(text: String, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(Res.t(R.string.csv_b15d91274e)) } },
        title = { Text(Res.t(R.string.csv_0459313646), fontSize = 15.sp) },
        text = {
            Column(Modifier.heightIn(max = 380.dp)) {
                Text(text, fontSize = 10.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.verticalScroll(rememberScrollState()))
            }
        }
    )
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun SliderRow(title: String, value: Int, range: ClosedFloatingPointRange<Float>, label: String, onChange: (Int) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Row {
            Text(title, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt().coerceIn(range.start.toInt(), range.endInclusive.toInt())) },
            valueRange = range
        )
    }
}
