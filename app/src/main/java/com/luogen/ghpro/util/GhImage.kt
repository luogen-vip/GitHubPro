package com.luogen.ghpro.util

import android.content.Context
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.asFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapMerge
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * GitHub 图片取字节（不是取 JSON）。
 *
 * 背景：文本类文件走 api.github.com（一般很快），图片二进制另外有一个 raw.githubusercontent.com，
 * 这个域名在部分网络下会慢到一两分钟。所以图片同时试几条路，谁先回来用谁，不能一条条排队等。
 *
 * 候选：api contents(raw) → 镜像前缀 → 原始地址。并行发起，第一个成功立刻返回，其余马上取消。
 * 全部失败最多等 [RACE_TIMEOUT_MS]，不会让界面无限转圈。成功结果落本地缓存，第二次打开即本地秒开。
 */
object GhImage {

    /** 一次取图最多等这么久；超时就当失败，交给界面给“重新加载 / 直接下载”。 */
    private const val RACE_TIMEOUT_MS = 35_000L
    private const val MAX_BYTES = 12L * 1024 * 1024
    private const val KEEP_FILES = 300

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // 连不上就别死等：镜像不通时快速放弃，把时间让给能通的那条路。
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    // 代码列表一屏几十个图片文件，限一下并发，别把用户带宽全占了。
    private val gate = Semaphore(3)

    private fun dir(ctx: Context): File {
        val d = File(ctx.cacheDir, "ghimg")
        if (!d.exists()) d.mkdirs()
        return d
    }

    private fun key(owner: String, name: String, branch: String, path: String): String {
        val src = "$owner/$name/$branch/$path"
        val md = MessageDigest.getInstance("SHA-256").digest(src.toByteArray())
        val sb = StringBuilder()
        for (i in 0 until 20) sb.append(String.format("%02x", md[i]))
        return sb.toString()
    }

    /** 已经下载过就直接给本地文件，用来做“秒开”。 */
    fun cached(ctx: Context, owner: String, name: String, branch: String, path: String): File? {
        val f = File(dir(ctx), key(owner, name, branch, path))
        if (!f.isFile || f.length() <= 8) return null
        // 命中时刷新时间戳，缓存按“最近用过”淘汰。
        runCatching { f.setLastModified(System.currentTimeMillis()) }
        return f
    }

    private suspend fun fetch(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val b = Request.Builder()
                .url(url)
                .header("User-Agent", "GitHubPro/1.0")
                .header("Accept", "application/vnd.github.raw")
            // 凭证只发给 GitHub 自己的域名；镜像站是第三方，绝不能带 token。
            if (url.startsWith("https://api.github.com") || url.startsWith("https://raw.githubusercontent.com")) {
                val tk = Cfg.token
                if (!tk.isNullOrBlank()) b.header("Authorization", "Bearer $tk")
            }
            client.newCall(b.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                if (body.contentLength() > MAX_BYTES) return@use null
                val bytes = body.bytes()
                if (bytes.size < 8 || bytes.size > MAX_BYTES) null else bytes
            }
        }.getOrNull()
    }

    /** 多条路一起跑，谁先成功用谁；全挂就一直等到超时上限返回 null。 */
    private suspend fun race(urls: List<String>): ByteArray? = withTimeoutOrNull(RACE_TIMEOUT_MS) {
        urls.asFlow()
            .flatMapMerge(concurrency = urls.size) { u -> flow { emit(fetch(u)) } }
            .firstOrNull { it != null }
    }

    /**
     * 拿到图片对应的本地缓存文件；全部通路都失败返回 null（上层显示占位图标/失败提示即可，不抛异常）。
     * [directUrl] 是 contents 接口给的 download_url，可能是 raw 地址，优先用它拼镜像。
     * [mirrorCount] 允许带几个镜像候选（缩略图场景设小一点，省请求）。
     */
    suspend fun load(
        ctx: Context,
        owner: String,
        name: String,
        branch: String,
        path: String,
        directUrl: String? = null,
        mirrorCount: Int = 2
    ): File? {
        cached(ctx, owner, name, branch, path)?.let { return it }
        if (path.isBlank() || branch.isBlank()) return null
        val k = key(owner, name, branch, path)
        val raw = directUrl?.takeIf { it.startsWith("http") && it.contains("githubusercontent.com") }
            ?: "https://raw.githubusercontent.com/$owner/$name/$branch/${Api.encPath(path)}"
        val candidates = ArrayList<String>(6)
        // api 的 raw 形式：1MB 以内的图最快、最稳，和文本走同一条通路。
        candidates.add("https://api.github.com/repos/$owner/$name/contents/${Api.encPath(path)}?ref=${Api.enc(branch)}")
        // 镜像：国内加速用，取前几个就够，太多反而拖慢。
        runCatching {
            val m = Cfg.mirrorOf(raw)
            candidates.addAll(m.take(mirrorCount.coerceAtLeast(0)))
        }
        // 原始地址兜底（私有仓库、镜像不通时只能靠它）。
        candidates.add(raw)
        val bytes = gate.withPermit { race(candidates.distinct()) } ?: return null
        val ok = withContext(Dispatchers.IO) {
            runCatching {
                val tmp = File(dir(ctx), "$k.tmp")
                tmp.writeBytes(bytes)
                val dst = File(dir(ctx), k)
                if (dst.exists()) dst.delete()
                tmp.renameTo(dst) || dst.isFile
            }.getOrDefault(false)
        }
        if (!ok) return null
        prune(ctx)
        val f = File(dir(ctx), k)
        return if (f.isFile && f.length() > 8) f else null
    }

    /** 缓存目录最多留 300 张，超出按最久未用清掉，避免把用户空间吃满。 */
    private fun prune(ctx: Context) {
        runCatching {
            val files = dir(ctx).listFiles() ?: return
            if (files.size <= KEEP_FILES) return
            files.sortedBy { it.lastModified() }.take(files.size - KEEP_FILES).forEach { it.delete() }
        }
    }
}
