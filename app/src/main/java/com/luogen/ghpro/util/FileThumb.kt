package com.luogen.ghpro.util

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.MediaMetadataRetriever
import android.util.LruCache
import java.io.File
import java.util.zip.ZipFile

/**
 * 本地文件缩略图解析：安装包取真实应用图标，视频取首帧，图片取缩略图。
 *
 * 只认“手里已经有的文件”，不做任何联网请求：
 * - apk：直接从归档解析 AndroidManifest，读应用图标；
 * - xapk / apks / apkm：都是压缩容器，先找容器自带图标图，再取容器内真实 base.apk 的图标；
 * - 图片 / 视频：本地解码，按目标尺寸采样，不会把原图整张读进内存。
 *
 * 文件损坏、不是真正的安装包、编码不支持等一律返回 null，由调用方走默认样式，
 * 绝不画一个假图标骗人。结果按“路径 + 大小 + 修改时间 + 目标尺寸”缓存，列表滚动不重复解码。
 */
object FileThumb {

    private const val MAX_PX = 256

    /** 内存上限 8MB：图标都是小图，够列表和通知共用，又不会把堆撑爆。 */
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    private val APK_EXTS = setOf("apk", "xapk", "apks", "apkm")
    private val IMAGE_EXTS = setOf("png", "jpg", "jpeg", "webp", "bmp", "gif", "heic", "heif", "avif", "tiff", "ico")
    private val VIDEO_EXTS = setOf("mp4", "mkv", "mov", "webm", "avi", "3gp", "m4v", "mpg", "mpeg", "ts", "ogv")

    /** 容器内单个 apk 最大解压上限：超过就不落地，避免为一个图标复制几百 MB。 */
    private const val MAX_INNER_APK = 96L * 1024 * 1024

    fun isApkFamily(name: String): Boolean {
        val n = name.lowercase()
        return n.substringAfterLast('.', "") in APK_EXTS || n.contains(".apk.")
    }

    fun isImage(name: String): Boolean = name.lowercase().substringAfterLast('.', "") in IMAGE_EXTS

    fun isVideo(name: String): Boolean = name.lowercase().substringAfterLast('.', "") in VIDEO_EXTS

    /** 这个文件名有没有可能画出缩略图；界面据此决定要不要预留图标位置，避免异步到货后跳动。 */
    fun hasThumb(name: String): Boolean = isApkFamily(name) || isImage(name) || isVideo(name)

    fun cached(file: File, sizePx: Int = MAX_PX): Bitmap? = cache.get(keyOf(file, sizePx))

    fun bitmap(ctx: Context, file: File, sizePx: Int = MAX_PX): Bitmap? {
        if (!file.isFile || file.length() <= 0L) return null
        val key = keyOf(file, sizePx)
        cache.get(key)?.let { return it }
        val name = file.name
        val bmp = runCatching {
            when {
                isApkFamily(name) -> apkIcon(ctx, file, sizePx)
                isVideo(name) -> videoFrame(file, sizePx)
                isImage(name) -> decodeImage(file, sizePx)
                else -> null
            }
        }.getOrNull()
        if (bmp != null) cache.put(key, bmp)
        return bmp
    }

    private fun keyOf(file: File, sizePx: Int): String =
        "${file.absolutePath}|${file.length()}|${file.lastModified()}|$sizePx"

    // ---------- 安装包 ----------

    private fun apkIcon(ctx: Context, file: File, sizePx: Int): Bitmap? {
        val n = file.name.lowercase()
        // 纯 apk（含 apk.1 这类下载器改名）直接解析；容器格式再往里找。
        if (n.endsWith(".apk") || n.contains(".apk.")) {
            archiveIcon(ctx, file.absolutePath, sizePx)?.let { return it }
        }
        containerIcon(ctx, file, sizePx)?.let { return it }
        // 有些 “.apk” 实际是被重新打包的容器，或后缀写错；最后再兜一次容器解析。
        return if (n.endsWith(".apk") || n.contains(".apk.")) containerIcon(ctx, file, sizePx) else null
    }

    private fun archiveIcon(ctx: Context, path: String, sizePx: Int): Bitmap? = runCatching {
        val pm = ctx.packageManager
        val info = pm.getPackageArchiveInfo(path, PackageManager.GET_ACTIVITIES) ?: return@runCatching null
        val ai = info.applicationInfo ?: return@runCatching null
        // 归档里的应用不会自动挂资源路径，必须显式指回原文件，否则 loadIcon 只能拿到系统默认图。
        ai.sourceDir = path
        ai.publicSourceDir = path
        drawableToBitmap(ai.loadIcon(pm), sizePx)
    }.getOrNull()

    private fun containerIcon(ctx: Context, file: File, sizePx: Int): Bitmap? {
        val zip = runCatching { ZipFile(file) }.getOrNull() ?: return null
        try {
            // 1) 容器自带图标图：XAPK 一般是根目录 icon.png / icon.webp
            val iconEntry = runCatching {
                zip.entries().asSequence()
                    .filter { !it.isDirectory && isIconEntry(it.name) && it.size in 1..(4L * 1024 * 1024) }
                    .maxByOrNull { it.size }
            }.getOrNull()
            if (iconEntry != null) {
                val raw = runCatching { zip.getInputStream(iconEntry).use { it.readBytes() } }.getOrNull()
                if (raw != null) decodeBytes(raw, sizePx)?.let { return it }
            }
            // 2) 容器内真实的 base.apk：优先名字带 base 的，其次取体积最大的那个。
            val apkEntry = runCatching {
                zip.entries().asSequence()
                    .filter { !it.isDirectory && it.name.endsWith(".apk", true) && it.size in 1..MAX_INNER_APK }
                    .sortedByDescending { e ->
                        val base = e.name.substringAfterLast('/')
                        (if (base.contains("base", true)) 1_000_000_000L else 0L) + e.size
                    }
                    .firstOrNull()
            }.getOrNull() ?: return null
            val tmp = File(ctx.cacheDir, "thumb_${file.name.hashCode()}_${apkEntry.size}.apk")
            runCatching {
                if (!tmp.exists() || tmp.length() != apkEntry.size) {
                    zip.getInputStream(apkEntry).use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
                }
            }.getOrNull()
            if (!tmp.isFile || tmp.length() <= 0L) return null
            val bmp = archiveIcon(ctx, tmp.absolutePath, sizePx)
            runCatching { tmp.delete() }
            return bmp
        } catch (e: Exception) {
            return null
        } finally {
            runCatching { zip.close() }
        }
    }

    private fun isIconEntry(path: String): Boolean {
        val n = path.lowercase()
        if (!(n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".jpg") || n.endsWith(".jpeg"))) return false
        val base = n.substringAfterLast('/')
        if (n.contains("round") || n.contains("splash")) return false
        return base.startsWith("icon") || base.contains("app_icon") || base == "logo.png"
    }

    // ---------- 媒体 ----------

    private fun videoFrame(file: File, sizePx: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            val frame = r.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                ?: r.getFrameAtTime(0L)
            frame?.let { scale(it, sizePx) }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { r.release() }
        }
    }

    private fun decodeImage(file: File, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(file.absolutePath, opts)?.let { scale(it, sizePx) }
    }

    private fun decodeBytes(bytes: ByteArray, sizePx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= sizePx && bounds.outHeight / (sample * 2) >= sizePx) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.let { scale(it, sizePx) }
    }

    private fun scale(src: Bitmap, sizePx: Int): Bitmap {
        val max = maxOf(src.width, src.height)
        if (max <= sizePx || max <= 0) return src
        val ratio = sizePx.toFloat() / max
        val w = (src.width * ratio).toInt().coerceAtLeast(1)
        val h = (src.height * ratio).toInt().coerceAtLeast(1)
        return runCatching { Bitmap.createScaledBitmap(src, w, h, true) }.getOrDefault(src)
    }

    private fun drawableToBitmap(d: Drawable?, sizePx: Int): Bitmap? {
        if (d == null) return null
        if (d is BitmapDrawable) d.bitmap?.let { return scale(it, sizePx) }
        val w = d.intrinsicWidth.coerceAtLeast(sizePx)
        val h = d.intrinsicHeight.coerceAtLeast(sizePx)
        val bmp = runCatching { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }.getOrNull() ?: return null
        val canvas = Canvas(bmp)
        d.setBounds(0, 0, w, h)
        runCatching { d.draw(canvas) }
        return scale(bmp, sizePx)
    }
}
