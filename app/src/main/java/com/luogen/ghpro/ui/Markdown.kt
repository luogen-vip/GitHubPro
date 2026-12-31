package com.luogen.ghpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil.compose.AsyncImage
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed class MdBlock {
    data class Heading(val level: Int, val text: String) : MdBlock()
    data class Para(val text: String) : MdBlock()
    data class Bullet(val text: String, val marker: String) : MdBlock()
    data class Code(val lang: String, val text: String) : MdBlock()
    data class Image(val url: String, val alt: String) : MdBlock()
    data class ImageItem(val url: String, val alt: String) : MdBlock()
    data class ImageGroup(val items: List<ImageItem>) : MdBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MdBlock()
    data object Rule : MdBlock()
}

/** 图片扩展名：用于把裸链接里的图片地址识别成图片，而不是渲染成蓝色链接文字。 */
private val IMG_EXT = Regex(
    """\.(png|jpe?g|gif|webp|avif|svg|bmp|ico|heic|heif)(\?|#|$)""",
    RegexOption.IGNORE_CASE
)

private fun isImageUrl(u: String): Boolean = IMG_EXT.containsMatchIn(u.trim())

/** 徽章类小图：shields.io / 各类 badge 标签，按小尺寸横向显示，不按大图处理。 */
private fun isBadgeUrl(u: String): Boolean =
    u.contains("shields.io", true) || u.contains("badge.", true) || u.contains("/badge/", true)

private fun parseMd(md: String): List<MdBlock> {
    val out = ArrayList<MdBlock>()
    val lines = md.replace("\r\n", "\n").split("\n")
    val para = StringBuilder()
    val code = StringBuilder()
    var inCode = false
    var codeLang = ""

    fun flushPara() {
        if (para.isNotBlank()) out.add(MdBlock.Para(para.toString().trim()))
        para.setLength(0)
    }

    /** 翻译接口偶尔把半角竖线转成全角，这里先归一化再做表格判定。 */
    fun normalize(line: String): String = line.replace('｜', '|')

    fun cells(line: String): List<String> =
        normalize(cleanHtml(line)).trim().trim('|').split("|").map { it.trim() }

    fun looksTable(line: String): Boolean {
        val t = normalize(line).trim()
        return t.contains("|") && (t.startsWith("|") || t.contains(" | "))
    }

    /**
     * 严格表格解析：必须有标准分隔行（第二行全是 - : 空格），且列数不超过 8，
     * 才认定为表格。像“一行 50 多个语言链接用 | 分隔”这种列表行，不按表格，
     * 回退成普通段落正常换行，避免被压成几十列竖排、占出大片空白。
     */
    fun parseTable(group: List<String>): MdBlock.Table? {
        if (group.size < 2) return null
        val header = cells(group[0])
        if (header.isEmpty() || header.size > 8) return null
        val sep = cells(group[1])
        val sepOk = sep.all { it.replace(Regex("[\\-: ]"), "").isBlank() }
        if (!sepOk) return null
        val dataRows = group.drop(2).map { cells(it) }
        return MdBlock.Table(header, dataRows)
    }

    fun addPlainLine(rawLine: String) {
        val line = cleanHtml(rawLine)
        val imgs = IMG_INLINE.findAll(line).toList()
        if (imgs.isNotEmpty()) {
            flushPara()
            if (imgs.size >= 2) {
                out.add(
                    MdBlock.ImageGroup(
                        imgs.map {
                            MdBlock.ImageItem(it.groupValues[2].trim(), it.groupValues[1].trim())
                        }
                    )
                )
            } else {
                out.add(MdBlock.Image(imgs[0].groupValues[2].trim(), imgs[0].groupValues[1].trim()))
            }
            val rest = imgs.fold(line) { acc, m -> acc.replace(m.value, "") }
                .replace(Regex("[|\\-: ]"), "").trim()
            if (rest.isNotBlank()) out.add(MdBlock.Para(rest))
            return
        }
        // 裸图片地址兜底：没有 ![]() 语法，但行内出现图片直链，也直接抽成图片。
        val bareImgs = BARE_URL.findAll(line).mapNotNull { m ->
            val u = m.value.trimEnd('.', ',', ';', ':', ')', ']')
            if (isImageUrl(u)) u else null
        }.toList()
        if (bareImgs.isNotEmpty()) {
            flushPara()
            if (bareImgs.size >= 2) {
                out.add(MdBlock.ImageGroup(bareImgs.map { MdBlock.ImageItem(it, "") }))
            } else {
                out.add(MdBlock.Image(bareImgs[0], ""))
            }
            return
        }
        val imgMatch = IMG_LINE.matchEntire(line)
        if (imgMatch != null) {
            flushPara()
            out.add(MdBlock.Image(imgMatch.groupValues[2].trim(), imgMatch.groupValues[1].trim()))
            return
        }
        when {
            line.isBlank() -> flushPara()
            line.matches(Regex("^#{1,6}\\s+.*")) -> {
                flushPara()
                val level = line.takeWhile { it == '#' }.length
                out.add(MdBlock.Heading(level, line.dropWhile { it == '#' }.trim()))
            }
            line.matches(Regex("^([-*_])\\1{2,}\\s*$")) -> { flushPara(); out.add(MdBlock.Rule) }
            line.matches(Regex("^\\s*[-*+]\\s+.*")) -> {
                flushPara()
                out.add(MdBlock.Bullet(line.trimStart().removePrefix("-").removePrefix("*").removePrefix("+").trim(), "•"))
            }
            line.matches(Regex("^\\s*\\d+[.)]\\s+.*")) -> {
                flushPara()
                val num = line.trimStart().takeWhile { it.isDigit() }
                out.add(MdBlock.Bullet(line.trimStart().removePrefix(num).trimStart().removePrefix(".").removePrefix(")").trim(), "$num."))
            }
            line.startsWith(">") -> {
                flushPara()
                out.add(MdBlock.Para(line.dropWhile { it == '>' }.trim()))
            }
            else -> para.append(line).append('\n')
        }
    }

    var i = 0
    while (i < lines.size) {
        val line = lines[i].trimEnd()
        if (line.startsWith("```")) {
            if (inCode) {
                out.add(MdBlock.Code(codeLang, code.toString().trimEnd()))
                code.setLength(0); inCode = false; codeLang = ""
            } else {
                flushPara(); inCode = true; codeLang = line.removePrefix("```").trim()
            }
            i++; continue
        }
        if (inCode) { code.append(line).append('\n'); i++; continue }

        // 连续表格行：整组解析成表格块；解析失败时逐行回退，避免图片/文字被吞。
        if (looksTable(line)) {
            flushPara()
            val group = ArrayList<String>()
            while (i < lines.size && looksTable(lines[i].trimEnd())) {
                group.add(lines[i].trimEnd()); i++
            }
            val table = parseTable(group)
            if (table != null) out.add(table) else group.forEach { addPlainLine(it) }
            continue
        }

        addPlainLine(line)
        i++
    }
    if (inCode && code.isNotEmpty()) out.add(MdBlock.Code(codeLang, code.toString().trimEnd()))
    flushPara()
    return out
}

/** 整行独占的图片：![alt](url)，这类直接渲染成图片，不显示成蓝色链接文字。 */
private val IMG_LINE = Regex("!\\[([^\\]]*)]\\(([^)]+)\\)")

/** 行内/表格单元格里的图片语法：一行可能出现多张。 */
private val IMG_INLINE = Regex("!\\[([^\\]]*)]\\(([^)]+)\\)")

private val INLINE = Regex(
    "!\\[([^\\]]*)]\\(([^)]+)\\)" +            // image
        "|\\[([^\\]]*)]\\(([^)]+)\\)" +        // link
        "|\\*\\*([^*]+)\\*\\*" +               // bold
        "|`([^`]+)`" +                         // inline code
        "|~~([^~]+)~~" +                       // strike
        "|_([^_]+)_" +                         // italic
        "|\\*([^*]+)\\*"                       // italic star
)

/** 正文里直接出现的裸链接（无 Markdown 方括号）：http(s)://... 或 www.... */
private val BARE_URL = Regex(
    "https?://[^\\s()\\[\\]<>\"'，。；、]+" +
        "|www\\.[^\\s()\\[\\]<>\"'，。；、]+"
)

/** HTML <a href="...">文字</a>：转成 Markdown 链接，兼容单/双引号与无引号。 */
private val HTML_ANCHOR = Regex(
    "<a\\b[^>]*?href\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))[^>]*>(.*?)</a>",
    setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
)

/** HTML <img ...> 整标签，抽 src / alt 后转成 Markdown 图片。 */
private val HTML_IMG = Regex("<img\\b[^>]*>", setOf(RegexOption.IGNORE_CASE))

/** 把 README / 评论里混入的 HTML 标签转成 Markdown 或直接剥离，避免 `<p align=center>` 源码泄漏到正文。 */
private fun cleanHtml(src: String): String {
    var s = src
    s = HTML_ANCHOR.replace(s) { mr ->
        val href = mr.groupValues[1].ifBlank { mr.groupValues[2].ifBlank { mr.groupValues[3] } }
        val text = mr.groupValues[4].ifBlank { href }
        "[$text]($href)"
    }
    s = HTML_IMG.replace(s) { mr ->
        val whole = mr.value
        val srcU = Regex("src\\s*=\\s*\"([^\"]*)\"", setOf(RegexOption.IGNORE_CASE)).find(whole)?.groupValues?.get(1)
            ?: Regex("src\\s*=\\s*'([^']*)'", setOf(RegexOption.IGNORE_CASE)).find(whole)?.groupValues?.get(1) ?: ""
        val alt = Regex("alt\\s*=\\s*\"([^\"]*)\"", setOf(RegexOption.IGNORE_CASE)).find(whole)?.groupValues?.get(1)
            ?: Regex("alt\\s*=\\s*'([^']*)'", setOf(RegexOption.IGNORE_CASE)).find(whole)?.groupValues?.get(1) ?: ""
        "![$alt]($srcU)"
    }
    // 其余 HTML 标签（<p>、<br>、<strong>、<span>、<div> 等）只保留文字，标签整体删掉。
    s = Regex("<[^>]+>").replace(s, "")
    // 嵌套结构 [![alt](img)](href)：图片已单独渲染，外层链接的 href 不要泄漏成下方一整条蓝色长 URL。
    s = Regex("!\\[([^\\]]*)]\\(([^)]+)\\)]\\(([^)]*)\\)").replace(s, "![$1]($2)")
    // 空链接 [](url) 直接去掉。
    s = Regex("\\[\\s*]\\([^)]*\\)").replace(s, "")
    return s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&nbsp;", " ").trim()
}

/** 校验 Markdown 链接 href 是否为合法可打开地址；锚点 / 含中文 / 空格 / 纯文字一律判为非法。 */
private fun isValidHref(u: String): Boolean {
    val x = u.trim().trim().removeSurrounding("`")
    if (x.isBlank() || x.startsWith("#")) return false
    if (x.startsWith("http://") || x.startsWith("https://") || x.startsWith("mailto:") ||
        x.startsWith("tel:") || x.startsWith("sms:") || x.startsWith("data:")) return true
    // 相对路径不能含中文或空白。
    if (x.any { it.isWhitespace() || it.code in 0x4E00..0x9FFF }) return false
    // 相对文件/目录路径：含 /，或带文件扩展名。
    return x.contains('/') || Regex("^[^.]+\\.[A-Za-z0-9]{1,5}$").matches(x)
}

/** 极简 Markdown 渲染：标题、段落、列表、代码块、加粗、行内代码、链接可点；图片直显、表格网格。 */
@Composable
fun MdText(
    md: String,
    modifier: Modifier = Modifier,
    baseSize: Int = 13,
    imageBase: String? = null,
    linkBase: String? = null
) {
    val ctx = LocalContext.current

    @Composable
    fun InlineText(text: String, size: Int, bold: Boolean = false, modifier: Modifier = Modifier) {
        val codeBg = MaterialTheme.colorScheme.surfaceVariant
        val codeFg = MaterialTheme.colorScheme.onSurface
        val annotated = remember(text, bold, codeBg, codeFg, linkBase) {
            buildInline(text, bold, codeBg, codeFg, linkBase)
        }
        ClickableText(
            text = annotated,
            style = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = size.sp, lineHeight = (size + 5).sp,
                fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal),
            modifier = modifier,
            onClick = { offset ->
                annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { a ->
                    openUrl(ctx, a.item)
                }
            }
        )
    }

    var viewerUrl by remember { mutableStateOf<String?>(null) }

    @Composable
    fun ThumbBox(url: String, alt: String, modifier: Modifier) {
        Box(
            modifier
                .clip(RoundedCornerShape(8.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f), RoundedCornerShape(8.dp))
                .clickable { viewerUrl = url }
        ) {
            AsyncImage(
                model = url,
                contentDescription = alt.ifBlank { "image" },
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(110.dp)
            )
        }
    }

    @Composable
    fun CellContent(cell: String, modifier: Modifier) {
        val imgs = IMG_INLINE.findAll(cell).toList()
        if (imgs.isEmpty()) {
            InlineText(cell, size = baseSize - 1, modifier = modifier)
            return
        }
        Column(modifier) {
            imgs.forEach { m ->
                val url = resolveImgUrl(m.groupValues[2].trim(), imageBase)
                ThumbBox(url, m.groupValues[1].trim(), Modifier.fillMaxWidth().padding(vertical = 2.dp))
            }
            val rest = imgs.fold(cell) { acc, m -> acc.replace(m.value, "") }
                .replace(Regex("[|\\-: ]"), "").trim()
            if (rest.isNotBlank()) {
                Text(rest, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, lineHeight = 13.sp)
            }
        }
    }

    val blocks = remember(md) { parseMd(md) }
    SelectionContainer {
    Column(modifier) {
        blocks.forEach { b ->
            when (b) {
                is MdBlock.Code -> {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .horizontalScroll(rememberScrollState())
                            .padding(10.dp)
                    ) {
                        Text(b.text, fontFamily = FontFamily.Monospace, fontSize = (baseSize - 1).sp,
                            color = MaterialTheme.colorScheme.onSurface, lineHeight = (baseSize + 3).sp)
                    }
                }
                is MdBlock.Image -> {
                    val url = resolveImgUrl(b.url, imageBase)
                    if (isBadgeUrl(url)) {
                        // 徽章（shields.io 等小标签）：按原始比例小高度显示，不拉伸成整宽大图，也不重复叠 alt 文字。
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.Center
                        ) {
                            AsyncImage(
                                model = url,
                                contentDescription = b.alt.ifBlank { "badge" },
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.height(22.dp).clickable { viewerUrl = url }
                            )
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                            if (b.alt.isNotBlank()) {
                                Text(b.alt, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2, lineHeight = 14.sp, modifier = Modifier.padding(bottom = 3.dp))
                            }
                            AsyncImage(
                                model = url,
                                contentDescription = b.alt.ifBlank { "image" },
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                                    .clickable { viewerUrl = url }
                            )
                        }
                    }
                }
                is MdBlock.ImageGroup -> {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        b.items.forEach { item ->
                            val url = resolveImgUrl(item.url, imageBase)
                            ThumbBox(url, item.alt, Modifier.weight(1f))
                        }
                    }
                    val altText = b.items.map { it.alt }.filter { it.isNotBlank() }.joinToString("、")
                    if (altText.isNotBlank()) {
                        Text(altText, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2, lineHeight = 13.sp)
                    }
                }
                is MdBlock.Table -> {
                    val cols = b.headers.size
                    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth()) {
                            b.headers.forEach { h ->
                                Text(
                                    h, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        b.rows.forEach { row ->
                            Row(Modifier.fillMaxWidth()) {
                                for (c in 0 until cols) {
                                    CellContent(
                                        row.getOrNull(c).orEmpty(),
                                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                is MdBlock.Rule -> {
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outline))
                    Spacer(Modifier.height(8.dp))
                }
                is MdBlock.Heading -> {
                    Spacer(Modifier.height(if (b.level <= 2) 8.dp else 4.dp))
                    val size = when (b.level) { 1 -> baseSize + 7; 2 -> baseSize + 4; 3 -> baseSize + 2; else -> baseSize + 1 }
                    InlineText(b.text, size = size, bold = true)
                }
                is MdBlock.Bullet -> Row(Modifier.padding(vertical = 1.dp)) {
                    Text(b.marker, fontSize = baseSize.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(18.dp))
                    InlineText(b.text, size = baseSize)
                }
                is MdBlock.Para -> {
                    InlineText(b.text, size = baseSize)
                    Spacer(Modifier.height(4.dp))
                }
                is MdBlock.ImageItem -> { /* 仅作为 ImageGroup 元素，不单独渲染 */ }
            }
        }
    }
    }

    viewerUrl?.let { url ->
        androidx.compose.ui.window.Dialog(
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
            onDismissRequest = { viewerUrl = null }
        ) {
            Box(
                Modifier.fillMaxSize().background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize().clickable { viewerUrl = null }
                )
                Text(
                    "✕",
                    color = Color.White,
                    fontSize = 18.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.TopStart)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.5f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clickable { viewerUrl = null }
                )
            }
        }
    }
}

/** 图片地址补全：绝对地址原样返回；相对路径按 README 所在目录拼接。 */
/** 常见顶级域名：点后段落在这个集合里才判为外部站点域名；md/json/png 这类文件扩展名不算。 */
private val TOP_DOMAINS = setOf(
    "com", "org", "net", "io", "ai", "dev", "gg", "xyz", "cc", "co", "me", "top", "app",
    "run", "online", "site", "win", "shop", "store", "tech", "info", "biz", "name", "mobi",
    "travel", "asia", "eu", "uk", "de", "fr", "jp", "cn", "hk", "tw", "sg", "kr", "au", "ca",
    "us", "ru", "in", "br", "mx", "ar", "cl", "za", "ng", "ke", "eg", "ma", "pk", "ph", "id",
    "my", "th", "vn", "sa", "ae", "il", "tr", "pl", "nl", "be", "ch", "at", "se", "no", "dk",
    "fi", "es", "it", "pt", "gr", "cz", "sk", "hu", "ro", "bg", "hr", "rs", "ua", "lv", "lt",
    "ee", "ie"
)

/**
 * 去掉相对路径前缀后，首段是「二级域名.顶级域名」形态才判为外部站点链接。
 * 像 README.md、submission.json 这种根目录文件，点后是扩展名，不判外链，仍按仓库内相对路径处理。
 */
private fun looksLikeExternalHost(u: String): Boolean {
    val first = u.removePrefix("./").removePrefix("/").removePrefix("www.")
        .substringBefore('/').trim()
    if (first.isBlank()) return false
    val dot = first.lastIndexOf('.')
    if (dot <= 0 || dot == first.length - 1) return false
    val tld = first.substring(dot + 1).lowercase()
    return tld in TOP_DOMAINS
}

private fun resolveImgUrl(raw: String, base: String?): String {
    val u = raw.trim()
    if (u.startsWith("data:")) return u
    if (u.startsWith("http://") || u.startsWith("https://")) return blobToRaw(u)
    if (looksLikeExternalHost(u)) return "https://" + u.removePrefix("./").removePrefix("/").trimStart()
    if (base.isNullOrBlank()) return u
    val rel = u.removePrefix("./").removePrefix("/").trimStart()
    return base.trimEnd('/') + "/" + rel
}

/** GitHub 仓库文件页 blob 链接不能直接当图片显示，改成 raw 直链给 Coil 解码。 */
private fun blobToRaw(u: String): String {
    val m = Regex("^https?://(?:www\\.)?github\\.com/([^/]+)/([^/]+)/blob/([^/]+)/(.+)$").find(u)
        ?: return u
    val (o, r, b, p) = m.destructured
    return "https://raw.githubusercontent.com/$o/$r/$b/$p"
}

/** 链接地址补全：绝对 / 锚点 / 邮箱 / data 原样；仓库内相对路径按链接基址拼接。 */
private fun resolveLinkUrl(raw: String, base: String?): String {
    val u = raw.trim().removeSurrounding("`")
    if (u.isBlank()) return u
    if (u.startsWith("http://") || u.startsWith("https://") || u.startsWith("mailto:") ||
        u.startsWith("data:") || u.startsWith("#")) return u
    // 裸域名形式的外部站点链接，补 https 后交给 WebView，不要拼成仓库内 blob 相对路径。
    if (looksLikeExternalHost(u)) return "https://" + u.removePrefix("./").removePrefix("/").trimStart()
    if (base.isNullOrBlank()) return u
    val rel = u.removePrefix("./").removePrefix("/").trimStart()
    return base.trimEnd('/') + "/" + rel
}

private fun buildInline(src: String, bold: Boolean, codeBg: Color, codeFg: Color, linkBase: String?): AnnotatedString = buildAnnotatedString {
    val cleaned = cleanHtml(src)
    var last = 0
    fun plain(raw: String) {
        val s = renderEmojiCodes(raw)
        if (s.isEmpty()) return
        val boldStyle = SpanStyle(fontWeight = if (bold) FontWeight.SemiBold else null)
        var p = 0
        for (m in BARE_URL.findAll(s)) {
            if (m.range.first > p) withStyle(boldStyle) { append(s.substring(p, m.range.first)) }
            val url = m.value.trimEnd('.', ',', ';', ':', ')', ']')
            if (isImageUrl(url) || !isValidHref(url)) {
                // 裸图片地址 / 非法 URL 不当成可点链接，按普通文本显示，避免蓝色链接文字。
                withStyle(boldStyle) { append(url) }
            } else {
                pushStringAnnotation("URL", resolveLinkUrl(url, linkBase))
                withStyle(SpanStyle(color = GH.blue, textDecoration = TextDecoration.Underline)) { append(url) }
                pop()
            }
            p = m.range.last + 1
        }
        if (p < s.length) withStyle(boldStyle) { append(s.substring(p)) }
    }
    for (m in INLINE.findAll(cleaned)) {
        plain(cleaned.substring(last, m.range.first))
        val imgAlt = m.groups[1]?.value
        val imgUrl = m.groups[2]?.value
        val linkText = m.groups[3]?.value
        val linkUrl = m.groups[4]?.value
        val b = m.groups[5]?.value
        val code = m.groups[6]?.value
        val strike = m.groups[7]?.value
        val italic1 = m.groups[8]?.value
        val italic2 = m.groups[9]?.value
        when {
            imgUrl != null -> {
                // 图片语法在块层已抽成图片；这里残留的 alt 按普通文本显示，不再渲染成蓝色“[图片]”链接。
                val alt = imgAlt.orEmpty().trim().removeSurrounding("`")
                if (alt.isNotBlank()) append(alt)
            }
            linkUrl != null -> {
                val hrefRaw = linkUrl.trim().removeSurrounding("`")
                val label = linkText?.takeIf { it.isNotBlank() }?.trim()?.removeSurrounding("`") ?: hrefRaw
                if (isValidHref(hrefRaw)) {
                    val href = resolveLinkUrl(hrefRaw, linkBase)
                    pushStringAnnotation("URL", href)
                    withStyle(SpanStyle(color = GH.blue, textDecoration = TextDecoration.Underline)) { append(renderEmojiCodes(label)) }
                    pop()
                } else {
                    // 锚点 / 非法地址 / 误把文字当链接：不挂可点注解、不着蓝色，按普通文字原样显示。
                    if (label.isNotBlank()) append(renderEmojiCodes(label))
                }
            }
            b != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(renderEmojiCodes(b)) }
            code != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg, color = codeFg)) { append(" $code ") }
            strike != null -> withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(strike) }
            italic1 != null -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(renderEmojiCodes(italic1)) }
            italic2 != null -> withStyle(SpanStyle(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic)) { append(renderEmojiCodes(italic2)) }
        }
        last = m.range.last + 1
    }
    plain(cleaned.substring(last))
}

/**
 * 单段可点内联文本：用于议题/评论/发行版说明等纯文本块，保留原有字号样式，
 * 只把里面的 Markdown / 裸链接解析成可点链接，非链接内容照常显示，长按复制不受影响。
 */
@Composable
fun MdInlineText(
    text: String,
    style: TextStyle,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    linkBase: String? = null,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val codeBg = MaterialTheme.colorScheme.surfaceVariant
    val codeFg = MaterialTheme.colorScheme.onSurface
    val annotated = remember(text, style, codeBg, codeFg, linkBase) {
        buildInline(text, false, codeBg, codeFg, linkBase)
    }
    val resolvedStyle = if (style.color == Color.Unspecified)
        style.copy(color = MaterialTheme.colorScheme.onSurface) else style
    ClickableText(
        text = annotated,
        style = resolvedStyle,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier,
        onClick = { offset ->
            annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { a ->
                openUrl(ctx, a.item)
            }
        }
    )
}
