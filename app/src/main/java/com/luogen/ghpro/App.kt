package com.luogen.ghpro

import android.app.Application
import android.content.Context
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.decode.SvgDecoder
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.Favorites
import com.luogen.ghpro.sync.CrashReporter
import com.luogen.ghpro.sync.Notifier
import com.luogen.ghpro.sync.SyncScheduler
import com.luogen.ghpro.sync.SyncEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.luogen.ghpro.download.Downloader

object AppCtx {
    lateinit var app: Application
    fun get(): Context = app
}

class App : Application(), ImageLoaderFactory {
    /** 全局图片加载器：显式注册 SVG 解码器，确保 shields.io 这类徽章 SVG 能被 Coil 解码。 */
    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(false)
            .build()

    override fun onCreate() {
        super.onCreate()
        AppCtx.app = this
        Cfg.init(this)
        Favorites.init(this)
        Downloader.markInterrupted()
        Cfg.seedSingleAccountIfNeeded()
        Api.token = Cfg.token
        Notifier.createChannels(this)
        CrashReporter.install(this)
        SyncScheduler.schedule(this)
        // App 冷启动立即补一次同步：后台被清理期间漏掉的提及/指派/Star 仓库被删，也能马上弹系统通知
        if (!Cfg.token.isNullOrBlank()) {
            CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
                runCatching { SyncEngine.syncOnce(this@App, true) }
            }
        }
        // 前台服务不在 Application.onCreate 直接拉起：Android 12+ 在后台/冷启动阶段限制
        // startForegroundService，直接启动会抛 ForegroundServiceStartNotAllowedException 并导致启动崩溃。
        // 改由 MainActivity 进入前台后按开关启动；后台同步仍由 WorkManager/一次性同步兜底。
        if (Cfg.token.isNullOrBlank().not() && CrashReporter.lastCrash(this) != null) {
            CrashReporter.autoUpload(this)
        }
    }
}
