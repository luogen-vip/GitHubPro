package com.luogen.ghpro.data

import android.content.Context
import android.content.SharedPreferences
import com.luogen.ghpro.AppCtx
import com.luogen.ghpro.accounts.SystemAccounts
import com.google.gson.Gson

object Cfg {
    private const val NAME = "ghpro_cfg"

    /** 系统账户条目的写入需要 Context；App 还没初始化时返回 null，直接跳过。 */
    private fun appCtx(): Context? = AppCtx.orNull()
    private lateinit var sp: SharedPreferences

    // 实测 ghfast 支持 Range 分片；gh-proxy 在 2026-11 多次 503。快的放第一位，避免每次先撞死线路。
    const val DEFAULT_MIRRORS = "https://ghfast.top/|https://gh-proxy.com/|https://ghproxy.net/"
    private const val OLD_DEFAULT_MIRRORS = "https://gh-proxy.com/|https://ghfast.top/|https://ghproxy.net/"

    fun init(ctx: Context) {
        if (::sp.isInitialized) return
        sp = ctx.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        if (!sp.getBoolean("mirrors_seeded", false)) {
            sp.edit().putString("mirrors", DEFAULT_MIRRORS).putBoolean("mirrors_seeded", true).apply()
        }
        // 镜像默认值按地区决定：预设镜像都是中国大陆可用的加速节点，能明显提速；
        // 但在境外往往直连 GitHub 更稳、这些节点可能根本连不上，反而拖慢甚至失败。
        // 用户之前手动设过值的保持不动，只有从未设置过才按地区给默认。
        if (!sp.contains("use_mirror")) {
            sp.edit().putBoolean("use_mirror", defaultMirrorEnabled()).apply()
        }
        // v1.0.9 及更早版本把“纯浏览”也记成最近使用；升级到 1.0.11 清一次旧活动时间，
        // 之后只有新建/跑任务/发版/上传/Star/关注/议题等真实操作才会排到最上面。
        if (!sp.getBoolean("activity_clean_v11", false)) {
            sp.edit().remove("repo_activity").putBoolean("activity_clean_v11", true).apply()
        }
        // 旧默认镜像里有 3 个已失效（gitmirror / moeyy / llkk），只清理这几个，用户自己加的不动
        if (!sp.getBoolean("mirrors_clean_v12", false)) {
            val dead = setOf("https://hub.gitmirror.com/", "https://github.moeyy.xyz/", "https://gh.llkk.cc/")
            val oldAll = (sp.getString("mirrors", DEFAULT_MIRRORS) ?: "").split("|")
            val known = setOf("https://ghfast.top/", "https://gh-proxy.com/", "https://ghproxy.net/") + dead
            val cur = oldAll.filter { it.isNotBlank() && it.trimEnd('/') + "/" !in dead }
            // 如果只是旧的 6 个默认镜像，就按实测最快的顺序重置；用户自己加的镜像保持原样
            val value = if (cur.isNotEmpty() && cur.all { it.trimEnd('/') + "/" in known }) DEFAULT_MIRRORS
                        else cur.ifEmpty { DEFAULT_MIRRORS.split("|") }.joinToString("|")
            sp.edit().putString("mirrors", value)
                .putBoolean("mirrors_clean_v12", true).apply()
        }
        // 1.0.12 起默认 64 线程（可调到 128），多线程和加速镜像默认开启
        if (!sp.getBoolean("download_cfg_v12", false)) {
            sp.edit().putInt("threads", 64).putBoolean("mt", true).putBoolean("use_mirror", sp.getBoolean("use_mirror", defaultMirrorEnabled()))
                .putBoolean("download_cfg_v12", true).apply()
        }
        // v1.0.36：默认镜像顺序改成实测能分片、且当前可用的 ghfast 优先；只动“纯默认三条”的用户，自定义镜像不碰。
        if (!sp.getBoolean("mirrors_order_v13", false)) {
            val raw = sp.getString("mirrors", OLD_DEFAULT_MIRRORS) ?: OLD_DEFAULT_MIRRORS
            val cur = raw.split("|").filter { it.isNotBlank() }.map { it.trimEnd('/') + "/" }
            val known = setOf("https://ghfast.top/", "https://gh-proxy.com/", "https://ghproxy.net/")
            if (cur.size == 3 && cur.all { it in known }) {
                sp.edit().putString("mirrors", DEFAULT_MIRRORS).apply()
            }
            sp.edit().putBoolean("mirrors_order_v13", true).apply()
        }
    }

    var token: String?
        get() = sp.getString("token", null)
        set(v) {
            sp.edit().putString("token", v).apply()
            Api.token = v
        }

    /** 登录页尚未提交的令牌草稿；切换语言 / 重建界面后保留，成功登录后清空。 */
    var loginTokenDraft: String
        get() = sp.getString("login_token_draft", "") ?: ""
        set(v) { sp.edit().putString("login_token_draft", v).apply() }

    /** 登录页当前选中的标签；切换语言 / 重建界面后保持用户所在标签。 */
    var loginTab: Int
        get() = sp.getInt("login_tab", 0)
        set(v) { sp.edit().putInt("login_tab", v).apply() }

    var login: String?
        get() = sp.getString("login", null)
        set(v) { sp.edit().putString("login", v).apply() }

    /** 已 Star / 正在关注 的仓库，本地持久化：进详情页时星星状态不会先闪成未 Star。 */
    private fun starSet(): MutableSet<String> =
        (sp.getStringSet("starred_repos", emptySet()) ?: emptySet()).toMutableSet()

    fun isStarredCached(full: String): Boolean = starSet().contains(full)
    fun replaceStarred(full: Set<String>) = sp.edit().putStringSet("starred_repos", full).apply()

    /** 上次同步时真实 Star 名单；仓库被作者删除/转私有后，下一次同步就能发现并通知。 */
    var starredSnapshot: Set<String>
        get() = sp.getStringSet("starred_snapshot_v12", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("starred_snapshot_v12", v).apply()

    fun setStarredCached(full: String, on: Boolean) {
        val s = starSet()
        if (on) s.add(full) else s.remove(full)
        sp.edit().putStringSet("starred_repos", s).apply()
    }

    var userName: String?
        get() = sp.getString("uname", null)
        set(v) { sp.edit().putString("uname", v).apply() }

    var avatar: String?
        get() = sp.getString("avatar", null)
        set(v) { sp.edit().putString("avatar", v).apply() }

    var oauthClientId: String?
        get() = sp.getString("oauth_cid", null)
        set(v) { sp.edit().putString("oauth_cid", v).apply() }

    // ---------- 多账号管理 ----------
    /** 单个已保存的 GitHub 账号；login 不区分大小写作为去重键。 */
    data class AccountProfile(
        val login: String,
        val token: String,
        val name: String?,
        val avatar: String?
    )

    /** 同时保存的账号数量上限；超出后最早登录的被挤掉。 */
    const val MAX_ACCOUNTS = 5

    var accounts: List<AccountProfile>
        get() = try {
            localGson.fromJson(sp.getString("accounts", "[]"), Array<AccountProfile>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) { emptyList() }
        set(v) { sp.edit().putString("accounts", localGson.toJson(v.take(MAX_ACCOUNTS))).apply() }

    var currentLogin: String?
        get() = sp.getString("current_login", null)
        set(v) { sp.edit().putString("current_login", v).apply() }

    private fun applyIdentity(acc: AccountProfile) {
        Api.token = acc.token
        // 让 设置 → 账户 里的条目跟当前登录身份一致（登录、切号都会走到这里）
        SystemAccounts.ensure(appCtx(), acc.login)
        sp.edit()
            .putString("token", acc.token)
            .putString("login", acc.login)
            .putString("uname", acc.name)
            .putString("avatar", acc.avatar)
            .apply()
    }

    /** 登录成功后调用：已存在则更新凭证并切到该账号，否则追加。返回是否原本已存在。 */
    fun upsertAccount(login: String, token: String, name: String?, avatar: String?): Pair<AccountProfile, Boolean> {
        val list = accounts.toMutableList()
        val idx = list.indexOfFirst { it.login.equals(login, ignoreCase = true) }
        val acc = AccountProfile(login, token, name, avatar)
        val existed = idx >= 0
        if (existed) list[idx] = acc else {
            list.add(acc)
            while (list.size > MAX_ACCOUNTS) list.removeAt(0)
        }
        accounts = list
        currentLogin = login
        applyIdentity(acc)
        return acc to existed
    }

    /** 切换到已保存账号；账号不存在返回 false。 */
    fun switchAccount(login: String): Boolean {
        val acc = accounts.firstOrNull { it.login.equals(login, ignoreCase = true) } ?: return false
        currentLogin = acc.login
        applyIdentity(acc)
        return true
    }

    /** 删除已保存账号；若删的是当前账号，自动回退到第一个，没有则清空身份。 */
    fun removeAccount(login: String) {
        val list = accounts.filterNot { it.login.equals(login, ignoreCase = true) }
        accounts = list
        if (currentLogin?.equals(login, ignoreCase = true) == true) {
            val next = list.firstOrNull()
            if (next != null) {
                currentLogin = next.login
                applyIdentity(next)
            } else {
                currentLogin = null
                sp.edit().remove("token").remove("login").remove("uname").remove("avatar").apply()
                Api.token = null
                SystemAccounts.remove(appCtx())
            }
        }
    }

    /** 老版本单账号升级：把当前登录身份补进多账号列表，只补一次。 */
    fun seedSingleAccountIfNeeded() {
        if (accounts.isNotEmpty()) return
        val t = token ?: return
        val l = login ?: return
        accounts = listOf(AccountProfile(l, t, userName, avatar))
        currentLogin = l
    }

    var mirrors: MutableSet<String>
        get() = (sp.getString("mirrors", DEFAULT_MIRRORS) ?: "").split("|").filter { it.isNotBlank() }.toMutableSet()
        set(v) { sp.edit().putString("mirrors", v.joinToString("|")).apply() }

    /** 中国大陆（按时区和系统地区判断）默认用镜像；境外默认直连，可用性优先。 */
    fun defaultMirrorEnabled(): Boolean {
        val country = java.util.Locale.getDefault().country
        val tz = java.util.TimeZone.getDefault().id
        return country.equals("CN", true) || country.equals("CN", true) ||
            tz in setOf("Asia/Shanghai", "Asia/Chongqing", "Asia/Harbin", "Asia/Urumqi", "Asia/Kashgar", "PRC", "Asia/Macau")
    }

    var useMirror: Boolean
        get() = sp.getBoolean("use_mirror", defaultMirrorEnabled())
        set(v) { sp.edit().putBoolean("use_mirror", v).apply() }

    var multiThread: Boolean
        get() = sp.getBoolean("mt", true)
        set(v) { sp.edit().putBoolean("mt", v).apply() }

    var downThreads: Int
        get() = sp.getInt("threads", 64)
        set(v) { sp.edit().putInt("threads", v).apply() }

    var pollSeconds: Int
        // 前台监听默认 2 秒；老版本默认 20 秒只迁移一次，之后用户自己选的值仍优先。
        get() {
            val v = sp.getInt("poll_s", 2)
            if (v == 20 && !sp.getBoolean("poll_fast_migrated", false)) {
                sp.edit().putInt("poll_s", 2).putBoolean("poll_fast_migrated", true).apply()
                return 2
            }
            return v
        }
        set(v) {
            sp.edit().putInt("poll_s", v).putBoolean("poll_fast_migrated", true).apply()
        }

    /** 单独关掉通知的仓库，默认全部开启。 */
    private fun mutedSet(): MutableSet<String> =
        (sp.getStringSet("muted_repos", emptySet()) ?: emptySet()).toMutableSet()

    fun isRepoMuted(full: String): Boolean = mutedSet().contains(full)

    fun setRepoMuted(full: String, muted: Boolean) {
        val s = mutedSet()
        if (muted) s.add(full) else s.remove(full)
        sp.edit().putStringSet("muted_repos", s).apply()
    }

    var notifyEnabled: Boolean
        get() = sp.getBoolean("notify", true)
        set(v) { sp.edit().putBoolean("notify", v).apply() }

    /** 崩溃日志自动上报：默认关闭。开启后才会用当前账号在 Cfg.crashRepo 里建公开 Issue。 */
    var crashUpload: Boolean
        get() = sp.getBoolean("crash_upload", false)
        set(v) { sp.edit().putBoolean("crash_upload", v).apply() }

    var watchEnabled: Boolean
        // 新装默认开启；关闭过的用户仍保留自己的选择。
        get() = sp.getBoolean("watch_enabled", true)
        set(v) { sp.edit().putBoolean("watch_enabled", v).apply() }

    /**
     * 开机自启自检：记录最近一次「开机 / 更新后真的收到广播」的时间与累计次数。
     * 用途纯粹是排查——用户重启后如果设置页里这个时间没变，说明系统根本没把
     * BOOT_COMPLETED 送进来（是被系统拦了），而不是我们的服务起不来。
     */
    var bootSeenAt: Long
        get() = sp.getLong("boot_seen_at", 0L)
        set(v) { sp.edit().putLong("boot_seen_at", v).apply() }

    var bootSeenCount: Int
        get() = sp.getInt("boot_seen_count", 0)
        set(v) { sp.edit().putInt("boot_seen_count", v).apply() }

    /** 收到开机/更新广播时调用：只记事实，不在这里启动任何东西。 */
    fun markBootSeen() {
        sp.edit().putLong("boot_seen_at", System.currentTimeMillis())
            .putInt("boot_seen_count", bootSeenCount + 1).apply()
    }

    /**
     * 监听服务自身的三条诊断记录（只为了排查"通知栏没有、监听也没有"到底卡在哪：
     * 请求发出去了但服务没创建 / 服务创建了但前台通知失败 / 服务活着但轮询没成功）。
     */
    var watchSvcAt: Long
        get() = sp.getLong("watch_svc_at", 0L)
        set(v) { sp.edit().putLong("watch_svc_at", v).apply() }

    /** "ok" 或失败原因；空串表示服务还没被创建过。 */
    var watchFgState: String
        get() = sp.getString("watch_fg_state", "") ?: ""
        set(v) { sp.edit().putString("watch_fg_state", v).apply() }

    var watchLastPoll: Long
        get() = sp.getLong("watch_last_poll", 0L)
        set(v) { sp.edit().putLong("watch_last_poll", v).apply() }

    /** 最近一次是谁把服务叫起来的：boot（开机/更新广播）/ guard（看门狗）/ app（打开 App）。 */
    var lastStartFrom: String
        get() = sp.getString("last_start_from", "") ?: ""
        set(v) { sp.edit().putString("last_start_from", v).apply() }

    /** 开机广播那条路径里，startForegroundService 请求本身有没有成功发出去。 */
    var watchBootStart: String
        get() = sp.getString("watch_boot_start", "") ?: ""
        set(v) { sp.edit().putString("watch_boot_start", v).apply() }

    /** 打开 App 正在用流量时，浏览类操作的提醒；勾选不再提醒后关闭。 */
    var mobileBrowseWarn: Boolean
        get() = sp.getBoolean("mobile_browse_warn", true)
        set(v) {
            sp.edit().putBoolean("mobile_browse_warn", v).apply()
            Bus.mobileWarnChanged()
        }

    /** 开始用流量下载时的确认提醒；下载过程中仍会统计实际流量。 */
    var mobileDownloadWarn: Boolean
        get() = sp.getBoolean("mobile_download_warn", true)
        set(v) {
            sp.edit().putBoolean("mobile_download_warn", v).apply()
            Bus.mobileWarnChanged()
        }

    var autoRefresh: Boolean
        get() = sp.getBoolean("auto_refresh", true)
        set(v) { sp.edit().putBoolean("auto_refresh", v).apply() }

    /** 自动翻译仓库描述/议题正文；目标语言默认简体中文。 */
    var translateAuto: Boolean
        get() = sp.getBoolean("translate_auto", false)
        set(v) { sp.edit().putBoolean("translate_auto", v).apply() }

    var translateTarget: String
        get() = sp.getString("translate_target", "zh-CN") ?: "zh-CN"
        set(v) { sp.edit().putString("translate_target", v).apply() }

    /** 只用自定义接口：关掉内置线路，自定义全部失败就明确报错，不偷偷回落。 */
    var customOnly: Boolean
        get() = sp.getBoolean("translate_custom_only", false)
        set(v) { sp.edit().putBoolean("translate_custom_only", v).apply() }

    /** 自定义翻译接口（JSON 数组）。 */
    fun customEnginesRaw(): String = sp.getString("custom_engines", "") ?: ""
    fun setCustomEnginesRaw(v: String) { sp.edit().putString("custom_engines", v).apply() }

    /** 用户是否已确认过自动翻译会把内容发送到第三方翻译服务；未确认前不自动开启。 */
    var translateConsent: Boolean
        get() = sp.getBoolean("translate_consent", false)
        set(v) { sp.edit().putBoolean("translate_consent", v).apply() }

    var themeMode: Int   // 0 跟随系统 1 深色 2 浅色
        get() = sp.getInt("theme", 0)
        set(v) { sp.edit().putInt("theme", v).apply() }

    /** 界面语言：system 表示跟随系统；其它值使用 AppLocales 中的语言代码。 */
    var language: String
        get() = sp.getString("ui_language", "system") ?: "system"
        set(v) { sp.edit().putString("ui_language", v).apply() }

    /** 代码自动换行默认开启；关掉后恢复左右滑动，选择会保存在本地。 */
    var codeWrap: Boolean
        get() = sp.getBoolean("code_wrap", true)
        set(v) { sp.edit().putBoolean("code_wrap", v).apply() }

    /** 内置 WebView 浏览器标识：default / android / desktop / ios / custom。 */
    var uaMode: String
        get() = sp.getString("ua_mode", "default") ?: "default"
        set(v) { sp.edit().putString("ua_mode", v).apply() }

    /** 自定义 UA 字符串；仅 uaMode == custom 时生效。 */
    var customUa: String
        get() = sp.getString("ua_custom", "") ?: ""
        set(v) { sp.edit().putString("ua_custom", v).apply() }

    /** 我的 GitHub 状态本地缓存：设置后立即显示，重启 App 仍保留，同时服务端是真实生效的。 */
    var statusEmoji: String?
        get() = sp.getString("my_status_emoji", null)
        set(v) { sp.edit().putString("my_status_emoji", v).apply() }

    var statusMessage: String?
        get() = sp.getString("my_status_message", null)
        set(v) { sp.edit().putString("my_status_message", v).apply() }

    var statusBusy: Boolean
        get() = sp.getBoolean("my_status_busy", false)
        set(v) { sp.edit().putBoolean("my_status_busy", v).apply() }

    var statusExpiresAt: String?
        get() = sp.getString("my_status_expires", null)
        set(v) { sp.edit().putString("my_status_expires", v).apply() }

    var statusOrgId: String?
        get() = sp.getString("my_status_org_id", null)
        set(v) { sp.edit().putString("my_status_org_id", v).apply() }

    var statusOrgLogin: String?
        get() = sp.getString("my_status_org_login", null)
        set(v) { sp.edit().putString("my_status_org_login", v).apply() }

    var statusOrgName: String?
        get() = sp.getString("my_status_org_name", null)
        set(v) { sp.edit().putString("my_status_org_name", v).apply() }

    fun saveStatus(s: com.luogen.ghpro.data.UserStatus?) {
        statusEmoji = s?.emoji
        statusMessage = s?.message
        statusBusy = s?.limitedAvailability ?: false
        statusExpiresAt = s?.expiresAt
        statusOrgId = s?.organizationId
        statusOrgLogin = s?.organizationLogin
        statusOrgName = s?.organizationName
    }

    /** 本地已读的通知 id：即使刷新时服务端还没来得及更新，也不会再冒到“未读”里。 */
    var notifReadIds: Set<String>
        get() = sp.getStringSet("notif_read_ids", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("notif_read_ids", v.toList().takeLast(800).toSet()).apply() }

    /** 用户在本机清掉的通知 id：GitHub 没有删除通知的 API，只能持久化隐藏，刷新也绝不回来。 */
    var notifHiddenIds: Set<String>
        get() = sp.getStringSet("notif_hidden_ids", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("notif_hidden_ids", v.toList().takeLast(2000).toSet()).apply() }

    /** “清除全部通知”的时间戳：比它旧的远端/本地通知永久不在本机显示，之后的新通知仍然正常出现。 */
    var notifClearAt: Long
        get() = sp.getLong("notif_clear_at", 0L)
        set(v) { sp.edit().putLong("notif_clear_at", v).apply() }

    /** 自动清理超过多少小时的通知；0 表示关闭。和隐藏 id 一样持久化，不是只清屏。 */
    var notifAutoClearHours: Int
        get() = sp.getInt("notif_auto_clear_hours", 0)
        set(v) { sp.edit().putInt("notif_auto_clear_hours", v.coerceAtLeast(0)).apply() }

    var lastSeenNotificationIds: Set<String>
        get() = sp.getStringSet("seen_notif", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("seen_notif", v.toSet()).apply() }

    /** 已经发过“发行版更新”系统通知的路由；升级后不会因为旧通知已读而漏掉新版本，也不会重复提醒。 */
    var releaseNotifiedRoutes: Set<String>
        get() = sp.getStringSet("release_notified_routes", emptySet())?.toSet() ?: emptySet()
        set(v) { sp.edit().putStringSet("release_notified_routes", v.toList().takeLast(500).toSet()).apply() }

    fun markReleaseNotified(route: String) {
        if (route.isBlank()) return
        releaseNotifiedRoutes = releaseNotifiedRoutes + route
    }

    /** 本地动态持久化：GitHub 的 notifications 接口不包含所有 Actions/合并事件，App 自己记录一份。 */
    private val localGson = Gson()
    var localNotices: List<LocalNotice>
        get() = try {
            localGson.fromJson(sp.getString("local_notices", "[]"), Array<LocalNotice>::class.java)?.toList() ?: emptyList()
        } catch (e: Exception) { emptyList() }
        set(v) { sp.edit().putString("local_notices", localGson.toJson(v.take(120))).apply() }

    fun addLocalNotice(n: LocalNotice) {
        if (n.id.isBlank()) return
        localNotices = (listOf(n) + localNotices.filter { it.id != n.id }).take(120)
    }

    var snapshots: String
        get() = sp.getString("snapshots", "{}") ?: "{}"
        set(v) { sp.edit().putString("snapshots", v).apply() }

    var watchRepos: MutableSet<String>
        get() = sp.getStringSet("watch_repos", emptySet())?.toMutableSet() ?: mutableSetOf()
        set(v) { sp.edit().putStringSet("watch_repos", v.toSet()).apply() }

    /** 本地记录真实的订阅时间；GitHub 的订阅列表不返回订阅时间，历史订阅只能显示“未记录”。 */
    var watchTimes: MutableMap<String, Long>
        get() = parseTimes(sp.getString("watch_times", ""))
        set(v) { sp.edit().putString("watch_times", encodeTimes(v)).apply() }

    var followTimes: MutableMap<String, Long>
        get() = parseTimes(sp.getString("follow_times", ""))
        set(v) { sp.edit().putString("follow_times", encodeTimes(v)).apply() }

    private fun parseTimes(raw: String?): MutableMap<String, Long> {
        val out = mutableMapOf<String, Long>()
        raw?.split('|')?.forEach { row ->
            if (row.isBlank()) return@forEach
            val i = row.lastIndexOf('@')
            if (i <= 0) return@forEach
            val k = row.substring(0, i)
            val t = row.substring(i + 1).toLongOrNull() ?: return@forEach
            if (k.isNotBlank()) out[k] = t
        }
        return out
    }

    private fun encodeTimes(v: Map<String, Long>): String =
        v.entries.joinToString("|") { "${it.key}@${it.value}" }

    fun markWatch(full: String, on: Boolean, at: Long = System.currentTimeMillis()) {
        val set = watchRepos
        val times = watchTimes
        if (on) { set.add(full); times[full] = at } else { set.remove(full); times.remove(full) }
        watchRepos = set
        watchTimes = times
    }

    fun markFollow(login: String, on: Boolean, at: Long = System.currentTimeMillis()) {
        val times = followTimes
        if (on) times[login] = at else times.remove(login)
        followTimes = times
    }

    /** 重装/首次同步后自动把你的仓库和已 Star 的仓库放进监听列表；只播种一次，之后删掉不会再加回来。 */
    fun seedWatchRepos(repos: Collection<String>) {
        if (sp.getBoolean("watch_seeded_v19", false)) return
        val valid = repos.filter { it.contains("/") && it.substringBefore("/").isNotBlank() && it.substringAfter("/").isNotBlank() }
        if (valid.isEmpty()) return // 接口失败时不要标记已播种，下次继续补
        val current = watchRepos
        valid.take(180).forEach { current.add(it) }
        sp.edit().putStringSet("watch_repos", current.toSet())
            .putBoolean("watch_seeded_v19", true).apply()
    }


    var crashCount: Int
        get() = sp.getInt("crash_count", 0)
        set(v) { sp.edit().putInt("crash_count", v).apply() }

    var safeMode: Boolean
        get() = sp.getBoolean("safe_mode", false)
        set(v) { sp.edit().putBoolean("safe_mode", v).apply() }

    var crashRepo: String
        get() = sp.getString("crash_repo", "luogen-vip/GitHubPro") ?: "luogen-vip/GitHubPro"
        set(v) { sp.edit().putString("crash_repo", v).apply() }


    var recentRepos: List<String>
        get() = (sp.getString("recent_repos", "") ?: "").split("|").filter { it.isNotBlank() }
        set(v) { sp.edit().putString("recent_repos", v.take(20).joinToString("|")).apply() }

    fun touchRepo(full: String) {
        val cur = recentRepos
        val next = (listOf(full) + cur.filter { it != full }).take(20)
        recentRepos = next
        // 只有真实操作才记时间；单纯打开浏览不参与排序
        val now = System.currentTimeMillis()
        val old = (sp.getString("repo_activity", "") ?: "").split("|").filter { it.isNotBlank() }
        val mine = "$full@$now"
        sp.edit().putString("repo_activity",
            (listOf(mine) + old.filter { !it.startsWith("$full@") }).take(40).joinToString("|")).apply()
        Bus.activityChanged()
    }

    fun activityAt(full: String): Long {
        val raw = (sp.getString("repo_activity", "") ?: "").split("|").firstOrNull { it.startsWith("$full@") } ?: return 0L
        return raw.substringAfterLast('@').toLongOrNull() ?: 0L
    }

    /** 退出当前账号只清身份信息，保留其他已保存账号与用户设置：主题、下载、通知、镜像、监听、开关全部保留。 */
    fun logoutPreservingSettings() {
        sp.edit().remove("token").remove("login").remove("uname").remove("avatar").remove("current_login").apply()
        Api.token = null
        SystemAccounts.remove(appCtx())
    }

    fun clearAll() {
        val keepMirror = sp.getString("mirrors", DEFAULT_MIRRORS)
        val cid = oauthClientId
        sp.edit().clear().apply()
        sp.edit().putString("mirrors", keepMirror ?: DEFAULT_MIRRORS)
            .putString("oauth_cid", cid)
            .putBoolean("mirrors_seeded", true).apply()
        Api.token = null
        SystemAccounts.remove(appCtx())
    }

    // 精选仓库上次真实搜索结果：App 冷启动先显示这一份，再后台校准，避免每次都干等 Search API。
    fun featuredCache(sort: String): String? = sp.getString("featured_cache_$sort", null)
    fun saveFeaturedCache(sort: String, json: String) {
        sp.edit().putString("featured_cache_$sort", json).apply()
    }

    // 最近一次 README 译文（同一仓库/同一原文/同一目标语言才复用），再进同一页可以秒开。
    fun readmeTranslation(key: String): String? {
        if (sp.getString("readme_tr_key", null) != key) return null
        return sp.getString("readme_tr_text", null)
    }
    fun saveReadmeTranslation(key: String, text: String) {
        if (text.length > 120_000) return
        sp.edit().putString("readme_tr_key", key).putString("readme_tr_text", text).apply()
    }

    /** 取消订阅/取消关注后，把本地已经生成的旧通知一起清掉，避免还弹出“已订阅”。 */
    fun removeLocalNoticesForRepo(full: String) {
        if (full.isBlank()) return
        val keep = localNotices.filterNot { n ->
            val route = n.route.orEmpty()
            // route 形如 commit/owner/repo/sha、release/owner/repo/id、repo/owner/repo
            val seg = route.split("/")
            seg.size >= 3 && "${seg[1]}/${seg[2]}" == full
        }
        if (keep.size != localNotices.size) localNotices = keep
    }

    /** 上次真实下载成功的镜像排到第一，避免每次都先撞上刚好变慢的那一个。 */
    var preferredMirror: String
        get() = sp.getString("preferred_mirror", "") ?: ""
        set(v) = sp.edit().putString("preferred_mirror", v).apply()

    fun mirrorOf(url: String): List<String> {
        val out = ArrayList<String>()
        if (!useMirror) return out
        val pref = preferredMirror.trimEnd('/')
        mirrors.sortedByDescending { it.trimEnd('/') == pref && pref.isNotBlank() }
            .forEach { m -> if (m.isNotBlank()) out.add(m.trimEnd('/') + "/" + url) }
        return out
    }
}
