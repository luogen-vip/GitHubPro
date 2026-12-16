package com.luogen.ghpro

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.download.Downloader
import com.luogen.ghpro.ui.GH
import com.luogen.ghpro.ui.GHTheme
import com.luogen.ghpro.ui.Res
import com.luogen.ghpro.ui.UaPickerDialog
import com.luogen.ghpro.ui.UaPresets
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/** 内置浏览器：链接不跳外部 App，在本页打开；支持地址栏跳转、历史返回、刷新、复制、分享/其他应用、UA 切换、下载管理。 */
class WebViewActivity : ComponentActivity() {

    private var web: WebView? = null
    private var startUrl: String = ""

    companion object {
        private const val EXTRA_URL = "wv_url"

        fun open(ctx: Context, url: String?) {
            if (url.isNullOrBlank()) return
            val i = Intent(ctx, WebViewActivity::class.java).putExtra(EXTRA_URL, url)
            if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { ctx.startActivity(i) }
        }
    }

    /** 直链/可下载附件：命中这些扩展名交给下载管理；图片、网页、文本仍在页内查看。 */
    private val DOWNLOAD_EXTS = setOf(
        "apk", "aab", "zip", "rar", "7z", "tar", "gz", "tgz", "jar", "ipa",
        "exe", "msix", "msi", "deb", "dmg", "pdf", "epub", "doc", "docx",
        "xls", "xlsx", "ppt", "pptx", "csv"
    )

    @OptIn(ExperimentalMaterial3Api::class)
    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startUrl = intent?.getStringExtra(EXTRA_URL) ?: ""

        setContent {
            GHTheme(Cfg.themeMode) {
                var title by remember { mutableStateOf("") }
                var menuExpanded by remember { mutableStateOf(false) }
                var showUa by remember { mutableStateOf(false) }
                var progress by remember { mutableStateOf(0) }
                var editing by remember { mutableStateOf(false) }
                var query by remember { mutableStateOf("") }
                val context = LocalContext.current

                Scaffold(
                    topBar = {
                        androidx.compose.foundation.layout.Column {
                            TopAppBar(
                                navigationIcon = {
                                    IconButton(onClick = { onBack() }) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, Res.t(R.string.back))
                                    }
                                },
                                title = {
                                    if (editing) {
                                        OutlinedTextField(
                                            value = query,
                                            onValueChange = { query = it },
                                            singleLine = true,
                                            shape = RoundedCornerShape(20.dp),
                                            textStyle = TextStyle(
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontSize = 13.sp
                                            ),
                                            placeholder = {
                                                Text(Res.t(R.string.wv_search_hint), fontSize = 13.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            },
                                            leadingIcon = {
                                                Icon(Icons.Filled.Search, null, Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                            },
                                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                            keyboardActions = KeyboardActions(onSearch = {
                                                navigate(query)
                                                editing = false
                                            }),
                                            modifier = Modifier.fillMaxWidth().height(40.dp)
                                        )
                                    } else {
                                        Box(
                                            Modifier.fillMaxWidth()
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable {
                                                    query = web?.url ?: startUrl
                                                    editing = true
                                                }
                                        ) {
                                            Text(
                                                title.ifBlank { web?.url ?: startUrl },
                                                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                },
                                actions = {
                                    IconButton(onClick = { reload() }) {
                                        Icon(Icons.Filled.Refresh, Res.t(R.string.wv_refresh))
                                    }
                                    IconButton(onClick = {
                                        copyLink(context, web?.url ?: startUrl)
                                    }) {
                                        Icon(Icons.Filled.ContentCopy, Res.t(R.string.wv_copy_link))
                                    }
                                    IconButton(onClick = {
                                        shareLink(context, web?.url ?: startUrl)
                                    }) {
                                        Icon(Icons.Filled.Share, Res.t(R.string.wv_share))
                                    }
                                    Box {
                                        IconButton(onClick = { menuExpanded = true }) {
                                            Icon(Icons.Filled.MoreVert, Res.t(R.string.wv_more))
                                        }
                                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                            DropdownMenuItem(
                                                text = { Text(Res.t(R.string.wv_copy_link)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    copyLink(context, web?.url ?: startUrl)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(Res.t(R.string.wv_open_external)) },
                                                onClick = {
                                                    menuExpanded = false
                                                    openExternal(context, web?.url ?: startUrl)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text(Res.t(R.string.wv_ua_title)) },
                                                onClick = { menuExpanded = false; showUa = true }
                                            )
                                        }
                                    }
                                }
                            )
                            if (progress in 1..99) {
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.fillMaxWidth().height(2.dp),
                                    color = GH.blue
                                )
                            }
                        }
                    }
                ) { padding ->
                    AndroidView(
                        factory = { ctx ->
                            WebView(ctx).also { w ->
                                web = w
                                applySettings(w)
                                w.webChromeClient = object : WebChromeClient() {
                                    override fun onReceivedTitle(view: WebView?, t: String?) {
                                        title = t ?: view?.url ?: ""
                                    }
                                    override fun onProgressChanged(view: WebView?, p: Int) {
                                        progress = p.coerceIn(0, 100)
                                    }
                                }
                                w.webViewClient = object : WebViewClient() {
                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        progress = 100
                                        title = view?.title ?: url ?: ""
                                        // 让页面里的图片按屏幕宽度完整适配，避免进来就是放大的左上角局部。
                                        view?.evaluateJavascript(
                                            """(function(){
                                                document.querySelectorAll('img').forEach(function(i){
                                                    i.style.maxWidth='100%'; i.style.height='auto';
                                                });
                                            })();""".trimIndent(), null
                                        )
                                    }
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?, request: android.webkit.WebResourceRequest?
                                    ): Boolean {
                                        val url = request?.url?.toString() ?: return false
                                        // 非 http(s) 协议（mailto/tel 等）交给系统处理；其余在本页加载。
                                        return when {
                                            url.startsWith("mailto:") || url.startsWith("tel:") || url.startsWith("sms:") -> {
                                                runCatching {
                                                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                                }
                                                true
                                            }
                                            else -> false
                                        }
                                    }
                                }
                                w.setDownloadListener { url, _, contentDisposition, mimeType, contentLength ->
                                    handleDownload(w.context, url, contentDisposition, mimeType, contentLength)
                                }
                                w.loadUrl(startUrl)
                            }
                        },
                        modifier = Modifier.fillMaxSize().padding(padding)
                    )
                }
                if (showUa) {
                    UaPickerDialog(web = web, onDismiss = { showUa = false })
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { onBack() }
        })
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun applySettings(w: WebView) {
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            loadsImagesAutomatically = true
            cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            // 视口适配：让没有声明 viewport 的页面按手机屏幕宽度整体缩放到一屏，避免以桌面 980px 宽度渲染、内容偏到右侧。
            useWideViewPort = true
            loadWithOverviewMode = true
            // 保留双指缩放，但不显示系统缩放按钮。
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            textZoom = 100
            userAgentString = uaString()
        }
    }

    private fun uaString(): String? = when (Cfg.uaMode) {
        "android" -> UaPresets.android
        "desktop" -> UaPresets.desktop
        "ios" -> UaPresets.ios
        "custom" -> Cfg.customUa.takeIf { it.isNotBlank() }
        else -> null
    }

    private fun reload() {
        val w = web ?: return
        // 用当前地址重新发起一次加载，避免 reload 命中缓存/状态未刷新。
        val target = w.url ?: startUrl
        if (target.isNotBlank()) w.loadUrl(target) else w.reload()
    }

    private fun onBack() {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else finish()
    }

    /** 地址栏跳转：输入识别为网址则补 scheme 直接打开；否则按搜索词走搜索引擎。 */
    private fun navigate(input: String) {
        val raw = input.trim()
        if (raw.isBlank()) return
        val target = if (looksLikeUrl(raw)) {
            if (raw.startsWith("http://") || raw.startsWith("https://")) raw else "https://$raw"
        } else {
            "https://www.bing.com/search?q=" + URLEncoder.encode(raw, "UTF-8")
        }
        web?.loadUrl(target)
    }

    private fun looksLikeUrl(s: String): Boolean {
        if (s.startsWith("http://") || s.startsWith("https://")) return true
        val host = s.trim().removePrefix("www.")
        // 含点号且没有空格/中文，按网址处理；否则当搜索词。
        return host.contains('.') && host.none { it.isWhitespace() || it.code in 0x4E00..0x9FFF }
    }

    private fun copyLink(ctx: Context, url: String) {
        if (url.isBlank()) return
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("url", url))
        Toast.makeText(ctx, Res.t(R.string.wv_link_copied), Toast.LENGTH_SHORT).show()
    }

    /** 系统分享：弹出可选应用列表发送链接。 */
    private fun shareLink(ctx: Context, url: String) {
        if (url.isBlank()) return
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, url)
            }
            ctx.startActivity(Intent.createChooser(send, Res.t(R.string.wv_share)))
        }
    }

    /** 用其他应用打开：交给系统选择器，列出所有能处理该链接的应用，而不是硬编码默认浏览器。 */
    private fun openExternal(ctx: Context, url: String) {
        if (url.isBlank()) return
        runCatching {
            val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            ctx.startActivity(Intent.createChooser(i, Res.t(R.string.wv_open_external)))
        }
    }

    // ---------------- 下载管理（复用既有 Downloader 链路） ----------------

    private fun isDownload(url: String, disp: String?, mime: String?): Boolean {
        if (disp != null && disp.contains("attachment", true)) return true
        val ext = runCatching {
            Uri.parse(url).lastPathSegment?.substringAfterLast('.', "")?.lowercase(Locale.US)
        }.getOrNull() ?: ""
        if (ext in DOWNLOAD_EXTS) return true
        if (mime != null) {
            if (mime.startsWith("image/") || mime == "text/html" || mime == "text/plain") return false
            if (mime.startsWith("application/") || mime.startsWith("font/") ||
                mime.startsWith("video/") || mime.startsWith("audio/")) return true
        }
        return false
    }

    private fun fileNameFrom(url: String, disp: String?): String {
        disp?.let { d ->
            Regex("filename\\*=\\s*[^']*''([^;]+)", RegexOption.IGNORE_CASE).find(d)?.let { m ->
                runCatching { URLDecoder.decode(m.groupValues[1].trim('"'), "UTF-8") }.getOrNull()?.let { n ->
                    if (n.isNotBlank()) return n
                }
            }
            Regex("filename=\"?([^\";]+)", RegexOption.IGNORE_CASE).find(d)?.let { m ->
                val n = m.groupValues[1].trim('"')
                if (n.isNotBlank()) return n
            }
        }
        val last = runCatching { Uri.parse(url).lastPathSegment }.getOrNull()
        val dec = last?.let { runCatching { URLDecoder.decode(it, "UTF-8") }.getOrDefault(it) }
        return dec?.takeIf { it.isNotBlank() } ?: "download.bin"
    }

    private fun handleDownload(ctx: Context, url: String, disp: String?, mime: String?, len: Long) {
        if (!isDownload(url, disp, mime)) return
        val name = fileNameFrom(url, disp)
        Downloader.startDownload(
            ctx = ctx,
            rawUrl = url,
            fileName = name,
            token = null,
            useMirror = false,
            source = "网页",
            expectedSize = len,
            onDone = { f ->
                if (name.lowercase(Locale.US).endsWith(".apk")) Downloader.installApk(ctx, f)
                else Downloader.openExternal(ctx, f)
            }
        )
        Toast.makeText(ctx, Res.t(R.string.download_started, name), Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        web?.destroy()
        web = null
        super.onDestroy()
    }
}
