package com.luogen.ghpro.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.res.stringResource
import com.luogen.ghpro.R
import com.luogen.ghpro.AppCtx
import com.luogen.ghpro.data.AppLocales
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Label
import com.luogen.ghpro.data.Repo
import com.luogen.ghpro.data.UserStatus
import com.luogen.ghpro.download.DownloadState
import com.luogen.ghpro.download.Downloader
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

fun parseTime(iso: String?): Instant? = try {
    if (iso == null || iso.isBlank()) null else Instant.parse(iso)
} catch (e: Exception) { null }

fun timeAgo(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    // 全 App 统一用日历时间：今天/昨天/前天显示清楚，更早显示具体日期，避免“1 天前”把 47 小时说成 1 天。
    return notifTime(iso)
}

private val NOTIF_HM = DateTimeFormatter.ofPattern("HH:mm", Locale.CHINA)
private val NOTIF_MD = DateTimeFormatter.ofPattern(Res.t(R.string.csv_421991af6c), Locale.CHINA)
private val NOTIF_YMD = DateTimeFormatter.ofPattern(Res.t(R.string.csv_aa12d6cb8c), Locale.CHINA)

/**
 * 通知时间：今天显示“刚刚 / X 分钟前 / 今天 HH:mm”，跨天一律带日期。
 * 不能只显示 HH:mm：昨天的通知会被误看成今天；到第二天也必须自动从“今天”变成“昨天”。
 */
fun notifTime(iso: String?, nowMs: Long = System.currentTimeMillis()): String {
    val t = parseTime(iso) ?: return Res.t(R.string.csv_de0e13f708)
    if (t.toEpochMilli() <= 0L) return Res.t(R.string.csv_de0e13f708)
    val zone = ZoneId.systemDefault()
    val now = Instant.ofEpochMilli(nowMs)
    val at = t.atZone(zone)
    val nowAt = now.atZone(zone)
    val sec = Duration.between(t, now).seconds

    // GitHub/本机时间偶尔有几秒时钟偏差，极小未来时间仍按“刚刚”，不显示负数。
    if (sec in -60L..59L) return Res.t(R.string.csv_4181f7fe2a)

    if (at.toLocalDate() == nowAt.toLocalDate()) {
        if (sec in 60L..3599L) return Res.t(R.string.dyn_6eef1c57a8, sec / 60)
        return Res.t(R.string.dyn_3dc4b96f87, at.format(NOTIF_HM))
    }

    val date = at.toLocalDate()
    val today = nowAt.toLocalDate()
    return when {
        date == today.minusDays(1) -> Res.t(R.string.dyn_4dea22dc6e, at.format(NOTIF_HM))
        date == today.minusDays(2) -> Res.t(R.string.dyn_adc1a88b23, at.format(NOTIF_HM))
        date.year == today.year -> "${date.format(NOTIF_MD)} ${at.format(NOTIF_HM)}"
        else -> "${date.format(NOTIF_YMD)} ${at.format(NOTIF_HM)}"
    }
}

/** GitHub 的表情短码：状态里能选的全部，外加 README / 议题里最常见的那些。 */
val GH_EMOJI: Map<String, String> = mapOf(
    "art" to "🎨", "bust_in_silhouette" to "👤", "book" to "📖", "bug" to "🐛",
    "building_construction" to "🏗️", "chart_with_upwards_trend" to "📈", "computer" to "💻",
    "construction" to "🚧", "construction_worker" to "👷", "dart" to "🎯", "dependabot" to "🤖",
    "desktop_computer" to "🖥️", "email" to "📧", "eyes" to "👀", "facepalm" to "🤦",
    "family_man_woman_boy" to "👨‍👩‍👦", "fire" to "🔥", "four_leaf_clover" to "🍀",
    "heavy_check_mark" to "✔️", "white_check_mark" to "✅", "x" to "❌", "checkered_flag" to "🏁",
    "hole" to "🕳️", "house" to "🏠", "office" to "🏢", "infinity" to "♾️", "keyboard" to "⌨️",
    "label" to "🏷️", "large_blue_circle" to "🔵", "large_orange_diamond" to "🔶",
    "link" to "🔗", "lock" to "🔒", "unlock" to "🔓", "mag" to "🔍", "memo" to "📝",
    "mortar_board" to "🎓", "octocat" to "🐱", "paintbrush" to "🖌️", "partying_face" to "🥳",
    "pencil2" to "✏️", "penguin" to "🐧", "pig" to "🐖", "pill" to "💊",
    "plate_with_cutlery" to "🍽️", "popcorn" to "🍿", "pray" to "🙏", "rainbow" to "🌈",
    "recycle" to "♻️", "robot" to "🤖", "rocket" to "🚀", "scroll" to "📜", "shipit" to "🐿️",
    "shield" to "🛡️", "skull" to "💀", "sleeping" to "😴", "smile" to "😄",
    "speech_balloon" to "💬", "sparkles" to "✨", "star" to "⭐", "star2" to "🌟",
    "sunny" to "☀️", "technologist" to "🧑‍💻", "thinking" to "🤔", "thought_balloon" to "💭",
    "tada" to "🎉", "test_tube" to "🧪", "thumbsup" to "👍", "trophy" to "🏆",
    "umbrella" to "☂️", "wave" to "👋", "zap" to "⚡", "zzz" to "💤",
    "warning" to "⚠️", "exclamation" to "❗", "question" to "❓", "grey_question" to "❔",
    "heart" to "❤️", "blue_heart" to "💙", "green_heart" to "💚", "yellow_heart" to "💛",
    "purple_heart" to "💜", "broken_heart" to "💔", "two_hearts" to "💕",
    "coffee" to "☕", "beer" to "🍺", "pizza" to "🍕", "ramen" to "🍜", "cake" to "🍰",
    "airplane" to "✈️", "palm_tree" to "🌴", "evergreen_tree" to "🌲", "cactus" to "🌵",
    "video_game" to "🎮", "books" to "📚", "bookmark" to "🔖", "clipboard" to "📋",
    "hammer_and_wrench" to "🛠️", "wrench" to "🔧", "gear" to "⚙️", "package" to "📦",
    "bulb" to "💡", "boom" to "💥", "ambulance" to "🚑", "rotating_light" to "🚨",
    "arrow_up" to "⬆️", "arrow_down" to "⬇️", "arrow_right" to "➡️", "arrow_left" to "⬅️",
    "clap" to "👏", "ok_hand" to "👌", "muscle" to "💪", "point_right" to "👉",
    "crown" to "👑", "gem" to "💎", "gift" to "🎁", "moneybag" to "💰",
    "earth_africa" to "🌍", "globe_with_meridians" to "🌐", "satellite" to "📡",
    "hourglass" to "⌛", "alarm_clock" to "⏰", "watch" to "⌚", "iphone" to "📱",
    "key" to "🔑", "page_facing_up" to "📄", "pushpin" to "📌", "paperclip" to "📎",
    "loud_sound" to "🔊", "mega" to "📣", "love_letter" to "💌", "dizzy" to "💫",
    "snowflake" to "❄️", "watermelon" to "🍉", "unicorn" to "🦄", "tiger" to "🐯",
    "see_no_evil" to "🙈", "scream" to "😱", "sunglasses" to "😎", "wink" to "😉",
    "laughing" to "😆", "sob" to "😭", "yum" to "😋", "no_entry" to "⛔",
    "information_source" to "ℹ️", "tm" to "™", "top" to "🔝", "v" to "✌️",
    "white_flower" to "💮", "burst" to "💥", "shell" to "🐚",
    "space_invader" to "👾", "statue_of_liberty" to "🗽", "runner" to "🏃", "rewind" to "⏪"
)

private val EMOJI_CODE = Regex("""(?<![\w:]):([a-z0-9_+\-]{2,40}):(?![\w:])""")

/** 把 :rocket: 这类短码换成真正的表情；不认识的短码原样保留，不吞文字。 */
fun renderEmojiCodes(text: String): String {
    if (text.indexOf(':') < 0) return text
    return EMOJI_CODE.replace(text) { m -> GH_EMOJI[m.groupValues[1]] ?: m.value }
}

/** 同一种表情可能以短码还是图标两种形态出现，比较前统一成一种。 */
fun normEmoji(raw: String?): String {
    val v = raw?.trim().orEmpty()
    if (v.isEmpty()) return ""
    val key = v.removeSurrounding(":")
    return GH_EMOJI[key] ?: key.ifBlank { v }
}

fun prettyStatusEmoji(raw: String?): String {
    val v = raw?.trim().orEmpty()
    if (v.isBlank()) return ""
    val key = v.removeSurrounding(":")
    return GH_EMOJI[key] ?: renderEmojiCodes(v)
}

/** 状态文本；包含“仅某组织可见”，让用户一眼知道别人看不到的原因。 */
fun statusLine(s: UserStatus?, now: Instant = Instant.now()): String? {
    if (s == null) return null
    val expired = s.expiresAt?.let { raw ->
        runCatching { Instant.parse(raw).isBefore(now) }.getOrDefault(false)
    } ?: false
    if (expired) return null
    val emoji = prettyStatusEmoji(s.emoji)
    val msg = s.message?.trim().orEmpty()
    if (emoji.isBlank() && msg.isBlank() && !s.limitedAvailability) return null
    return buildString {
        if (emoji.isNotBlank()) append(emoji)
        if (msg.isNotBlank()) { if (isNotEmpty()) append(" "); append(msg) }
        if (s.limitedAvailability) { if (isNotEmpty()) append(" · "); append(Res.t(R.string.csv_0f187d38e5)) }
        val org = s.organizationLogin?.takeIf { it.isNotBlank() }
        if (org != null) { if (isNotEmpty()) append(" · "); append(Res.t(R.string.dyn_d93561b953, org)) }
    }
}

/** 我的状态对象；没有设置时相关展示会返回 null，不占额外一行。 */
fun myStatusObj(): UserStatus? = UserStatus(
    Cfg.statusEmoji, Cfg.statusMessage, Cfg.statusBusy, Cfg.statusExpiresAt,
    Cfg.statusOrgId, Cfg.statusOrgLogin, Cfg.statusOrgName
)

/** 头像旁的我的状态；没有设置时返回 null，不占额外一行。 */
fun myStatusLine(): String? = statusLine(myStatusObj())

/** 状态文字部分（不含表情），表情交给 StatusEmoji 单独画。 */
fun statusTextOnly(s: UserStatus?, now: Instant = Instant.now()): String? = statusLine(s?.copy(emoji = null), now)

/** GitHub 表情图片地址；标准表情都有 png，组织自定义表情不在这个路径，加载失败就只留文字。 */
fun emojiImageUrl(code: String): String = "https://github.githubassets.com/images/icons/emoji/$code.png"

/**
 * 状态里的表情：认识的短码直接用 Unicode 字模；不认识的短码去取 GitHub 官方表情图，
 * 保证像 :electron: 这种没有 Unicode 对应的也不会把原始英文短码显示给用户。
 */
@Composable
fun StatusEmoji(code: String?, size: androidx.compose.ui.unit.Dp = 14.dp) {
    val key = code?.trim()?.removeSurrounding(":")?.takeIf { it.isNotBlank() } ?: return
    val uni = GH_EMOJI[key]
    // 存的可能直接就是表情字符（本地缓存/用户手输），这种直接当文本画，别拿去拼图片地址
    val isGraphic = uni != null || key.any { it.code > 0x2000 }
    if (isGraphic) {
        Text(uni ?: key, fontSize = size.value.sp, maxLines = 1, softWrap = false)
        return
    }
    val context = LocalContext.current
    val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    val req = remember(key, px) {
        ImageRequest.Builder(context)
            .data(emojiImageUrl(key))
            .size(px)
            .crossfade(false)
            .memoryCacheKey("emoji:$key@$px")
            .build()
    }
    AsyncImage(model = req, contentDescription = null, modifier = Modifier.size(size))
}

/**
 * 状态 + 结束倒计时。倒计时按 GitHub 返回的 expiresAt 绝对时间计算，每秒只刷新这一行，
 * 不依赖页面是否重新加载；App 被杀掉再打开也会按当前时间重新算。
 */
@Composable
fun StatusLine(
    status: UserStatus?,
    prefix: String? = null,
    emptyText: String? = null,
    fontSize: TextUnit = 11.sp,
    color: Color = GH.blue,
    showCountdown: Boolean = true,
    maxLines: Int = 1,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val expiresAt = status?.expiresAt
    var nowMs by remember(expiresAt) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAt) {
        if (expiresAt.isNullOrBlank()) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            nowMs = now
            // 对齐到下一整秒，避免每秒刷新漂移；只刷新这一小块，不重载页面。
            delay((1000L - now % 1000L).coerceAtLeast(50L))
        }
    }
    val line = status?.let { statusTextOnly(it, Instant.ofEpochMilli(nowMs)) }
    val emojiCode = status?.emoji
    val rowModifier = if (onClick != null) modifier.clickable { onClick() } else modifier
    Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
        if (!prefix.isNullOrBlank()) {
            Text(prefix, fontSize = fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 130.dp))
        }
        // 只有表情没有文字也是有效状态，不能因为文字为空就当成“未设置”
        val hasEmoji = !emojiCode.isNullOrBlank()
        if (!hasEmoji && line.isNullOrBlank()) {
            if (!emptyText.isNullOrBlank()) {
                if (!prefix.isNullOrBlank()) Text("  ·  ", fontSize = fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(emptyText, fontSize = fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
        } else {
            if (!prefix.isNullOrBlank()) Text("  ·  ", fontSize = fontSize, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!emojiCode.isNullOrBlank()) {
                StatusEmoji(emojiCode, (fontSize.value + 2).dp)
                if (!line.isNullOrBlank()) Spacer(Modifier.width(3.dp))
            }
            if (line.isNullOrBlank()) Spacer(Modifier.weight(1f))
            else Text(line, fontSize = fontSize, color = color, maxLines = maxLines,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            val remaining = if (showCountdown) statusRemainingText(expiresAt, nowMs) else null
            if (remaining != null) {
                Spacer(Modifier.width(5.dp))
                Text(remaining, fontSize = 9.sp, color = color, maxLines = 1, softWrap = false,
                    modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp))
            }
        }
    }
}

/** 首页标题行用的独立倒计时徽标；没有状态/已到期时完全不占位。 */
@Composable
fun StatusCountdown(status: UserStatus?, modifier: Modifier = Modifier) {
    val expiresAt = status?.expiresAt
    var nowMs by remember(expiresAt) { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(expiresAt) {
        if (expiresAt.isNullOrBlank()) return@LaunchedEffect
        while (true) {
            val now = System.currentTimeMillis()
            nowMs = now
            delay((1000L - now % 1000L).coerceAtLeast(50L))
        }
    }
    val active = status?.let { statusLine(it, Instant.ofEpochMilli(nowMs)) } != null
    val remaining = if (active) statusRemainingText(expiresAt, nowMs) else null
    if (remaining != null) {
        Text(remaining, fontSize = 9.sp, color = GH.blue, maxLines = 1, softWrap = false,
            modifier = modifier.background(GH.blue.copy(alpha = 0.12f), RoundedCornerShape(4.dp))
                .padding(horizontal = 4.dp, vertical = 1.dp))
    }
}

/** 永久返回“永久”；有结束时间返回精确到秒的剩余时间。 */
fun statusRemainingText(expiresAt: String?, nowMs: Long = System.currentTimeMillis()): String? {
    if (expiresAt.isNullOrBlank()) return Res.t(R.string.csv_0ae2c2251a)
    val end = runCatching { Instant.parse(expiresAt).toEpochMilli() }.getOrNull() ?: return null
    val left = end - nowMs
    if (left <= 0) return null
    val total = (left + 999L) / 1000L
    val days = total / 86400L
    val hours = (total % 86400L) / 3600L
    val minutes = (total % 3600L) / 60L
    val seconds = total % 60L
    val clock = "%02d:%02d:%02d".format(hours, minutes, seconds)
    return if (days > 0) Res.t(R.string.remain_days, days, clock) else Res.t(R.string.remain_clock, clock)
}

fun fullTime(iso: String?): String {
    val t = parseTime(iso) ?: return ""
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault()).format(t)
}

private val CN_ZONE: ZoneId = ZoneId.systemDefault()

/** GitHub 额度重置时间按设备本地时区显示。 */
fun fullTimeCn(iso: String?): String {
    val t = parseTime(iso) ?: return ""
    return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(CN_ZONE).format(t)
}

fun clockCn(): String = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(CN_ZONE).format(Instant.now())

fun durationText(startIso: String?, endIso: String?, nowMs: Long = System.currentTimeMillis()): String = runCatching {
    val s = parseTime(startIso) ?: return ""
    val e = parseTime(endIso) ?: Instant.ofEpochMilli(nowMs)
    val d = Duration.between(s, e)
    if (d.isNegative) return ""
    val days = d.toDays()
    val h = d.toHours() % 24
    val m = d.toMinutes() % 60
    val sec = d.seconds % 60
    // GitHub 时间戳只精确到秒；同一个秒内完成的步骤以前会显示“0秒”，现在显示真实的小数秒
    val secText = if (d.seconds < 1) Res.t(R.string.csv_28c644cd52) else Res.t(R.string.csv_1da7adbbd9, d.toMillis() / 1000.0)
    buildString {
        if (days > 0) append(Res.t(R.string.dyn_510381cce1, days))
        if (h > 0) append(Res.t(R.string.dyn_326e824027, h))
        if (m > 0) append(Res.t(R.string.dyn_45c7e1a38d, m))
        if (days > 0 || h > 0 || m > 0) {
            if (sec > 0) append(Res.t(R.string.dyn_9c205b5f9f, sec))
        } else {
            append(secText)
        }
    }.ifEmpty { secText }
}.getOrDefault("")

/** 每秒对齐刷新一次当前时间；只在 active 时启动计时器。 */
@Composable
fun rememberNowMs(active: Boolean): Long {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(active) {
        if (!active) {
            now = System.currentTimeMillis()
            return@LaunchedEffect
        }
        while (true) {
            val n = System.currentTimeMillis()
            now = n
            delay((1000L - n % 1000L).coerceAtLeast(50L))
        }
    }
    return now
}

/** 正在运行的耗时每秒跳动；已完成的使用固定的结束时间，不跳。 */
@Composable
fun LiveDurationText(
    startIso: String?,
    endIso: String?,
    active: Boolean,
    fontSize: TextUnit,
    color: Color,
    prefix: String = ""
) {
    val now = rememberNowMs(active)
    Text(prefix + durationText(startIso, if (active) null else endIso, now),
        fontSize = fontSize, color = color, maxLines = 1, softWrap = false)
}

/** 详情里的“耗时”行；进行中每秒更新，完成后固定。 */
@Composable
fun KeyValueLiveDuration(
    label: String,
    startIso: String?,
    endIso: String?,
    active: Boolean,
    prefix: String = ""
) {
    val now = rememberNowMs(active)
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(prefix + durationText(startIso, if (active) null else endIso, now),
            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

fun copyText(ctx: android.content.Context, text: String, tip: String = Res.t(R.string.csv_52e6abbe5c)) {
    var ok: Boolean
    try {
        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText(Res.t(R.string.csv_97d0761438), text))
        ok = cm != null
    } catch (e: Exception) { ok = false }
    android.widget.Toast.makeText(ctx, if (ok) tip else Res.t(R.string.err_copy_failed), android.widget.Toast.LENGTH_SHORT).show()
}

/** 下载卡片统一显示：已下载 / 总大小 / 还剩。总大小来自服务器 Content-Length 或 API 的 size，不估算。 */
fun downloadAmountText(d: DownloadState): String {
    val done = humanSize(d.done)
    if (d.total > 0) {
        val left = (d.total - d.done).coerceAtLeast(0L)
        return if (d.done >= d.total) "$done / ${humanSize(d.total)}"
        else Res.t(R.string.dyn_d0f8a29186, done, humanSize(d.total), humanSize(left))
    }
    return Res.t(R.string.dyn_9703228c41, done)
}

fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024 * 1024 * 1024 -> String.format(Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
    else -> String.format(Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
}

fun reasonCn(r: String?): String = when (r) {
    "assign" -> Res.t(R.string.csv_0705f71c49)
    "mention" -> Res.t(R.string.csv_14f79eb5d7)
    "team_mention" -> Res.t(R.string.csv_ff42355b04)
    "review_requested" -> Res.t(R.string.csv_31b180e2cc)
    "author" -> Res.t(R.string.csv_2b2e790fc7)
    "comment" -> Res.t(R.string.csv_78c388ddfa)
    "state_change" -> Res.t(R.string.csv_74949e8790)
    "subscribed" -> Res.t(R.string.reason_subscribed)
    "manual" -> Res.t(R.string.csv_98ba29824c)
    "security_alert" -> Res.t(R.string.csv_84777ebf8b)
    "ci_activity" -> Res.t(R.string.csv_fe17d00fc6)
    "push" -> Res.t(R.string.csv_d16ebf3381)
    "star" -> Res.t(R.string.csv_b61410f5e1)
    "run" -> Res.t(R.string.csv_fe17d00fc6)
    "run_start" -> Res.t(R.string.csv_52429887b9)
    "release" -> Res.t(R.string.csv_f142dbd801)
    "release_asset" -> Res.t(R.string.csv_817f2ab97d)
    else -> r ?: ""
}

/** 英文界面用 K(=1000) / B(=10^9) 换算；中/繁用 万(=10000) / 亿(=10^8)，除数不能共用。 */
private fun isEnglishUi(): Boolean = AppLocales.resolvedCode(AppCtx.get()) == "en"

fun compactNum(n: Int?): String {
    val v = n ?: 0
    if (isEnglishUi()) {
        return when {
            v >= 1_000_000_000 -> Res.t(R.string.csv_51364df574, v / 1_000_000_000.0)
            v >= 10_000 -> Res.t(R.string.csv_80b156af8b, v / 1_000.0)
            else -> v.toString()
        }
    }
    return when {
        v >= 100_000_000 -> Res.t(R.string.csv_51364df574, v / 100_000_000.0)
        v >= 10_000 -> Res.t(R.string.csv_80b156af8b, v / 10_000.0)
        else -> v.toString()
    }
}

fun compactNumLong(v: Long): String {
    if (isEnglishUi()) {
        return when {
            v >= 1_000_000_000 -> Res.t(R.string.csv_51364df574, v / 1_000_000_000.0)
            v >= 10_000 -> Res.t(R.string.csv_80b156af8b, v / 1_000.0)
            else -> v.toString()
        }
    }
    return when {
        v >= 100_000_000 -> Res.t(R.string.csv_51364df574, v / 100_000_000.0)
        v >= 10_000 -> Res.t(R.string.csv_80b156af8b, v / 10_000.0)
        else -> v.toString()
    }
}

@Composable
fun Avatar(url: String?, size: Int = 32, modifier: Modifier = Modifier, name: String? = null) {
    val letter = (name ?: "GitHub").trim().take(1).uppercase().ifBlank { "G" }
    Box(
        modifier.size(size.dp).clip(CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), CircleShape)
            .background(GH.blue.copy(alpha = 0.18f)),
        contentAlignment = Alignment.Center
    ) {
        // GitHub 头像偶尔会 404 / 无头像 / 网络瞬断：底下永远有一层字母兜底，绝不会出现空白圆圈
        Text(letter, fontSize = (size * 0.42f).sp, color = GH.blue, fontWeight = FontWeight.Bold)
        // 不用 Subcompose 的“成功才组合内容”：AsyncImage 一进入组合就发请求，
        // 头像只要服务器有就立刻加载，不需要等用户滑动触发重组。
        val avatarPx = with(androidx.compose.ui.platform.LocalDensity.current) { size.dp.roundToPx() }
        val context = LocalContext.current
        // 关键：请求只在 url / 显示尺寸变化时重建；普通重组不再重新发一次图片请求。
        val req = remember(url, avatarPx) {
            ImageRequest.Builder(context)
                .data(url)
                .crossfade(false)
                // 头像只按实际显示尺寸解码，避免设置页滚到头像时解码大图造成一顿一顿。
                .size(avatarPx.coerceAtLeast(1))
                .memoryCacheKey("$url@$avatarPx")
                .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                .networkCachePolicy(coil.request.CachePolicy.ENABLED)
                .build()
        }
        AsyncImage(
            model = req,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
fun LabelChip(label: Label, onClick: (() -> Unit)? = null) {
    val c = try { Color(android.graphics.Color.parseColor("#" + label.color)) } catch (e: Exception) { MaterialTheme.colorScheme.onSurfaceVariant }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(c.copy(alpha = 0.18f))
            .border(1.dp, c.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label.name, fontSize = 11.sp, color = c, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun TinyTag(text: String, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Box(
        Modifier.clip(RoundedCornerShape(4.dp))
            .border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 1.dp)
    ) {
        Text(text, fontSize = 10.sp, color = color, maxLines = 1)
    }
}

/**
 * 仓库状态标签：私有 / 复刻 / 归档 / 已禁用。
 *
 * 收成一个组件的原因：列表卡片原先自己画了一套（私有+复刻+归档），详情页只画了「私有」，
 * 于是同一个仓库在列表里带「归档」，点进去却什么都没有，看着像状态丢了。
 * 现在列表、详情、选仓库等所有出现仓库名的地方都调这一个，不再各写一套。
 */
@Composable
fun RepoStateTags(repo: Repo, recent: Boolean = false, firstGap: Dp = 6.dp, gap: Dp = 4.dp) {
    if (repo.isPrivate) { Spacer(Modifier.width(firstGap)); TinyTag(stringResource(R.string.home_tag_private), GH.yellow) }
    if (repo.fork) { Spacer(Modifier.width(gap)); TinyTag(stringResource(R.string.home_tag_fork), MaterialTheme.colorScheme.onSurfaceVariant) }
    if (repo.archived) { Spacer(Modifier.width(gap)); TinyTag(stringResource(R.string.home_tag_archived), MaterialTheme.colorScheme.onSurfaceVariant) }
    if (repo.disabled) { Spacer(Modifier.width(gap)); TinyTag(stringResource(R.string.home_tag_disabled), GH.red) }
    if (recent) { Spacer(Modifier.width(gap)); TinyTag(stringResource(R.string.home_tag_recent), GH.blue) }
}

@Composable
fun StateChip(state: String?, status: String? = null, conclusion: String? = null) {
    val c = GH.statusColor(status, conclusion)
    val label = when {
        status == "in_progress" -> stringResource(R.string.in_progress)
        status == "queued" -> stringResource(R.string.queued)
        conclusion == "success" -> stringResource(R.string.success)
        conclusion == "failure" -> stringResource(R.string.failure)
        conclusion == "cancelled" -> stringResource(R.string.cancelled)
        conclusion == "skipped" -> stringResource(R.string.skipped)
        conclusion == "timed_out" -> stringResource(R.string.timed_out)
        conclusion == "startup_failure" -> stringResource(R.string.startup_failure)
        state == "open" -> stringResource(R.string.open)
        state == "closed" -> stringResource(R.string.closed)
        state == "merged" -> stringResource(R.string.merged)
        else -> status ?: conclusion ?: state ?: ""
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, fontSize = 12.sp, color = c, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun LoadingBox(text: String? = null) {
    Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = GH.blue)
            Spacer(Modifier.width(10.dp))
            Text(text ?: stringResource(R.string.loading), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
        }
    }
}

@Composable
fun EmptyBox(text: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
    }
}

@Composable
fun ErrorBox(msg: String?, onRetry: (() -> Unit)? = null) {
    if (isCancellationMessage(msg)) { LoadingBox(cancelMessage()); return }
    Column(
        Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("${stringResource(R.string.error_unknown)}：${messageOf(msg)}", color = GH.red, fontSize = 13.sp)
        if (onRetry != null) {
            Spacer(Modifier.height(10.dp))
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
        }
    }
}

@Composable
fun SectionTitle(text: String, trailing: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun KeyValue(label: String, value: String?, onClick: (() -> Unit)? = null) {
    if (value.isNullOrBlank()) return
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 5.dp)
    ) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(72.dp))
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

/** 列表滑动后出现的「一键回到顶部」小圆钮。 */
@Composable
fun SmallFab(modifier: Modifier = Modifier, onClick: () -> Unit) {
    androidx.compose.material3.SmallFloatingActionButton(
        onClick = onClick,
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) { androidx.compose.material3.Icon(Icons.Filled.ArrowUpward, Res.t(R.string.csv_c241c3646a)) }
}

@Composable
fun Divider1() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), thickness = 1.dp)
}

/** 内部下载状态键保持中文用于判断；这里只负责把显示文案翻译成当前语言。 */
fun downloadStatusText(status: String?): String = when (status) {
    "准备中" -> Res.t(R.string.csv_f76540a92e)
    "下载中" -> Res.t(R.string.csv_2d455ce5cd)
    "多线程下载" -> Res.t(R.string.csv_7b72bfdb3e)
    "已下载" -> Res.t(R.string.csv_9719fec8fe)
    "切换下载线路" -> Res.t(R.string.csv_2c20009c76)
    "多线程失败" -> Res.t(R.string.csv_1f15fa9621)
    "连接中" -> Res.t(R.string.csv_00135f0840)
    "重试中" -> Res.t(R.string.csv_d7a2a2936b)
    "合并中" -> Res.t(R.string.csv_7836c4e1f8)
    "等待网络" -> Res.t(R.string.csv_bb832bbb98)
    "等待 WiFi" -> Res.t(R.string.csv_1c9dc09ac2)
    "检测到移动数据" -> Res.t(R.string.csv_8e3c38f391)
    "等待确认流量" -> Res.t(R.string.csv_a40c3ce608)
    "已取消" -> Res.t(R.string.cancelled)
    "下载失败", "失败" -> Res.t(R.string.csv_65e200d30c)
    "已完成" -> Res.t(R.string.csv_fad5222ca0)
    "已中断（可重新下载）" -> Res.t(R.string.csv_9cc8a82c45)
    else -> when {
        status?.startsWith("下载中") == true -> Res.t(R.string.csv_2d455ce5cd)
        status?.startsWith("多线程下载") == true -> Res.t(R.string.csv_7b72bfdb3e)
        status?.startsWith("已下载") == true -> Res.t(R.string.csv_9719fec8fe)
        status?.startsWith("切换下载线路") == true -> Res.t(R.string.csv_2c20009c76)
        status?.startsWith("多线程失败") == true || status?.startsWith("多线程均失败") == true -> Res.t(R.string.csv_1f15fa9621)
        else -> status ?: ""
    }
}

fun appVersionName(ctx: android.content.Context): String = runCatching {
    ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: ""
}.getOrDefault("")

object Res {
    fun t(id: Int, vararg args: Any?): String {
        val ctx = LocaleCompat.wrap(AppCtx.get(), AppLocales.resolvedCode(AppCtx.get()))
        // 没有格式化参数时走不格式化的重载：避免静态文案里带 % 被误当成占位符而抛
        // MissingFormatArgumentException（搜索结果数量、时长等文案都踩过这个坑）。
        return if (args.isEmpty()) ctx.getString(id) else ctx.getString(id, *args)
    }
}

/**
 * 规范化待打开链接；非法 / 锚点片段 / 误把文字当成 URL 的情况返回 null，
 * 不再补出 `https://#-文字` 这种打不开的错链。
 */
fun normalizeUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    val u = url.trim().trimEnd('(', ')', ',', ';', ':', ']', '`')
    if (u.isBlank()) return null
    // 页内锚点 / 纯片段：App 内无法定位，忽略而不是拼成错链。
    if (u.startsWith("#")) return null
    if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("mailto:") ||
        u.startsWith("tel:") || u.startsWith("sms:") || u.startsWith("data:")) return u
    // 裸主机名：去掉 www. 后，主机段不能含中文、空格或非法字符，且需含点号。
    val host = u.removePrefix("www.")
    if (host.isBlank() || host.any { it.isWhitespace() || it.code in 0x4E00..0x9FFF } || !host.contains('.')) return null
    return "https://$u"
}

fun openUrl(context: android.content.Context, url: String?) {
    val full = normalizeUrl(url) ?: return
    // 站内 GitHub 链接（仓库/文件/议题/发行版等）优先走 App 内路由；附件直链入下载队列。
    when (val out = DeepLinkResolver.resolve(full)) {
        is DeepLinkOutcome.Route -> { DeepLinkBus.open(out.route, out.repoTab); return }
        is DeepLinkOutcome.Download -> {
            Downloader.startDownload(
                context, out.url, out.name, Cfg.token, useMirror = true,
                source = Res.t(R.string.deep_link_source)
            )
            DeepLinkBus.open("downloads")
            android.widget.Toast.makeText(context, Res.t(R.string.download_started, out.name), android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        is DeepLinkOutcome.Unsupported -> { /* 其余链接交给内置 WebView / 外部浏览器 */ }
    }
    return try {
        // 优先用内置 WebView 打开；内置页内可复制/分享/换 UA/返回。
        com.luogen.ghpro.WebViewActivity.open(context, full)
    } catch (e: Exception) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(full))
            if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (ex: Exception) {
            try { android.widget.Toast.makeText(context, Res.t(R.string.err_no_app_for_link), android.widget.Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
        }
    }
}

/**
 * 交系统浏览器打开（不进 App 内路由、也不进内置 WebView）。
 * 用于菜单里“在浏览器中打开”：弹出系统选择器，由用户默认浏览器接管。
 */
fun openExternalBrowser(context: android.content.Context, url: String?) {
    val full = normalizeUrl(url) ?: return
    try {
        val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(full))
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(Intent.createChooser(intent, Res.t(R.string.wv_open_external)))
    } catch (e: Exception) {
        try { android.widget.Toast.makeText(context, Res.t(R.string.err_no_app_for_link), android.widget.Toast.LENGTH_SHORT).show() } catch (_: Exception) { }
    }
}

/**
 * 系统分享：弹出可选应用列表，把标题 + 链接作为纯文本发送。
 */
fun shareUrl(ctx: android.content.Context, title: String, url: String) {
    val u = url.trim()
    if (u.isBlank()) return
    runCatching {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            val body = if (title.isBlank()) u else "$title\n$u"
            putExtra(Intent.EXTRA_TEXT, body)
        }
        if (ctx !is android.app.Activity) send.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(Intent.createChooser(send, Res.t(R.string.wv_share)))
    }
}

/** 由 owner/repo 拼出可直接打开的 GitHub 网页链接；path 如 /issues/12。 */
fun githubUrl(full: String, path: String = ""): String =
    "https://github.com/${full.trim('/')}${path}"

/** 把内部异常翻译成人话；被组合取消的请求不当作错误吓用户。 */
private fun cancelMessage(): String = Res.t(R.string.csv_5dc731b518)

private fun isCancellationMessage(msg: String?): Boolean {
    if (msg.isNullOrBlank()) return false
    // 只匹配协程取消的确切特征；不能用宽泛的 contains("cancel")，否则 GitHub 返回的
    // 「结论 cancelled/aborted」等正常业务错误会被误当成取消，页面一直转圈看不到真实报错。
    return msg.contains("coroutine scope left the composition") ||
        msg.contains("Job was cancelled") || msg.contains("StandaloneCoroutine was cancelled") ||
        msg.contains("Parent job is Cancelling") || msg.contains("CancellationException")
}

fun messageOf(msg: String?): String {
    if (msg.isNullOrBlank()) return Res.t(R.string.csv_d754781077)
    if (isCancellationMessage(msg)) return cancelMessage()
    if (msg.contains("Software caused connection abort") || msg.contains("Connection reset")) return Res.t(R.string.csv_50ff2c7cf9)
    return msg
}

/** 校验上传目标路径：拒绝 ../ 穿越、空段、控制字符与首尾斜杠。 */
fun validUploadPath(p: String): Boolean {
    if (p.isBlank() || p.startsWith("/") || p.endsWith("/")) return false
    val segs = p.split('/')
    if (segs.any { it.isBlank() || it == "." || it == ".." }) return false
    if (p.any { it.code in 0..31 || it.code == 127 }) return false
    return true
}
