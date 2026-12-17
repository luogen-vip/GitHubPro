package com.luogen.ghpro.sync

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import coil.ImageLoader
import coil.decode.SvgDecoder
import coil.executeBlocking
import coil.request.ImageRequest
import coil.request.ImageResult
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * 系统通知大图标解析：仓库 / 组织 / 用户头像统一走这里。
 * 优先内存缓存、其次磁盘缓存；取不到或失败一律返回 null，绝不阻塞通知、不抛异常。
 * 后台通知由 SyncEngine 的 IO 线程调用，executeBlocking 命中缓存时零网络等待。
 * 网络请求固定 1.5 秒超时：超时拿不到头像就放弃，通知照常带小图标发出，不会被头像拖慢。
 */
object AvatarIcon {
    private const val SIZE_PX = 128
    private const val CACHE_SUFFIX = "@notif$SIZE_PX"
    private const val TIMEOUT_MS = 1500L

    @Volatile
    private var loader: ImageLoader? = null

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun loader(ctx: Context): ImageLoader = loader ?: synchronized(this) {
        loader ?: ImageLoader.Builder(ctx.applicationContext)
            .okHttpClient(http)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(false)
            .build().also { loader = it }
    }

    fun bitmap(ctx: Context, url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        return runCatching {
            val cacheKey = "$url$CACHE_SUFFIX"
            val req = ImageRequest.Builder(ctx)
                .data(url)
                .size(SIZE_PX)
                .memoryCacheKey(cacheKey)
                .build()
            val result: ImageResult = loader(ctx).executeBlocking(req)
            val drawable = result.drawable ?: return@runCatching null
            (drawable as? BitmapDrawable)?.bitmap ?: drawable.toBitmap()
        }.getOrNull()
    }

    private fun Drawable.toBitmap(): Bitmap? {
        val w = intrinsicWidth.coerceAtLeast(1)
        val h = intrinsicHeight.coerceAtLeast(1)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        setBounds(0, 0, w, h)
        draw(canvas)
        return bmp
    }
}
