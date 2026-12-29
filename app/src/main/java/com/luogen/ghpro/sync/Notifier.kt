package com.luogen.ghpro.sync

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.luogen.ghpro.MainActivity
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Asset
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.ui.Res
import com.luogen.ghpro.ui.downloadStatusText

object Notifier {
    private val canceledIds = java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    const val CH_ACTION = "gh_action"
    const val CH_NOTIF = "gh_notif"
    const val CH_RELEASE = "gh_release"
    const val CH_DOWNLOAD = "gh_download"
    const val CH_DOWNLOAD_DONE = "gh_download_done"
    // 渠道 ID 换成 _v2：旧渠道当年建成 IMPORTANCE_MIN，而系统规定渠道重要性只能降不能升，
    // 再用同一个 ID 建是升不上去的。结果就是常驻通知一直被折叠进"静默通知"，
    // 状态栏没有图标、开机后也看不见 —— 用户自然以为"根本没在监听"。换新 ID 才拿得到 LOW。
    const val CH_SERVICE = "gh_service_v2"
    private const val CH_SERVICE_OLD = "gh_service"

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_ACTION, Res.t(R.string.csv_6c811f39be), NotificationManager.IMPORTANCE_HIGH).apply {
            description = Res.t(R.string.ch_action_desc)
        })
        nm.createNotificationChannel(NotificationChannel(CH_NOTIF, Res.t(R.string.csv_ee4f55ab59), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = Res.t(R.string.ch_notif_desc)
        })
        nm.createNotificationChannel(NotificationChannel(CH_RELEASE, Res.t(R.string.csv_212510fb1a), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = Res.t(R.string.ch_release_desc)
        })
        nm.createNotificationChannel(NotificationChannel(CH_DOWNLOAD, Res.t(R.string.csv_fc227d289b), NotificationManager.IMPORTANCE_LOW).apply {
            description = Res.t(R.string.ch_download_desc)
        })
        nm.createNotificationChannel(NotificationChannel(CH_DOWNLOAD_DONE, Res.t(R.string.csv_fc227d289b), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = Res.t(R.string.ch_download_done_desc)
            enableVibration(true)
        })
        nm.createNotificationChannel(NotificationChannel(CH_SERVICE, Res.t(R.string.csv_ae38f4eda5), NotificationManager.IMPORTANCE_LOW).apply {
            description = Res.t(R.string.ch_service_desc)
            setShowBadge(false)
        })
        // 旧渠道留着只会让用户在设置里看到两条同名渠道，删掉。
        runCatching { nm.deleteNotificationChannel(CH_SERVICE_OLD) }
    }

    private fun contentIntent(ctx: Context, route: String? = null, requestCode: Int = 0): PendingIntent {
        val i = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (!route.isNullOrBlank()) putExtra("open_route", route)
        }
        return PendingIntent.getActivity(ctx, requestCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    fun actionDone(ctx: Context, title: String, body: String, repo: String?, runUrl: String? = null, route: String? = null, avatarUrl: String? = null) {
        if (!Cfg.notifyEnabled) return
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_repo", repo)
            putExtra("open_url", runUrl)
            if (!route.isNullOrBlank()) putExtra("open_route", route)
        }
        val pi = PendingIntent.getActivity(ctx, (System.currentTimeMillis() % 10000).toInt(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val builder = NotificationCompat.Builder(ctx, CH_ACTION)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pi)
        AvatarIcon.bitmap(ctx, avatarUrl)?.let { builder.setLargeIcon(it) }
        safeNotify(ctx, builder.build(), (System.currentTimeMillis() % 100000).toInt())
    }

    fun generic(ctx: Context, title: String, body: String,
                route: String? = null,
                id: Int = (System.currentTimeMillis() % 100000).toInt(),
                avatarUrl: String? = null) {
        if (!Cfg.notifyEnabled) return
        val builder = NotificationCompat.Builder(ctx, CH_NOTIF)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent(ctx, route, id))
        AvatarIcon.bitmap(ctx, avatarUrl)?.let { builder.setLargeIcon(it) }
        safeNotify(ctx, builder.build(), id)
    }

    /**
     * 发行版专用通知：版本号、附件名和大小一次讲清；点通知精确跳对应发行版。
     * 如果只有一个 APK，额外给“下载 APK”按钮，直接发起下载，省掉进仓库再点下载。
     */
    fun release(
        ctx: Context,
        repo: String,
        tag: String,
        releaseName: String?,
        assets: List<Asset>,
        route: String?,
        isAssetUpdate: Boolean = false,
        addedAssets: List<Asset> = emptyList(),
        avatarUrl: String? = null
    ) {
        if (!Cfg.notifyEnabled) return
        val version = tag.ifBlank { releaseName?.takeIf { it.isNotBlank() } ?: Res.t(R.string.csv_d89a0b161b) }
        val allNames = assets.mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }
        val changed = (if (isAssetUpdate) addedAssets else assets)
            .mapNotNull { it.name?.takeIf { n -> n.isNotBlank() } }
        val fileLines = assets.take(8).joinToString("\n") { a ->
            val size = if (a.size > 0) "（${fmtBytes(ctx, a.size)}）" else ""
            "· ${a.name}$size"
        }
        val more = if (assets.size > 8) "\n${Res.t(R.string.release_more, assets.size - 8)}" else ""
        val header = if (isAssetUpdate) {
            if (changed.isEmpty()) Res.t(R.string.release_asset_changed, repo, version)
            else Res.t(R.string.release_asset_added, repo, version, changed.take(5).joinToString("、"))
        } else {
            Res.t(R.string.release_published, repo, version)
        }
        val body = buildString {
            append(header)
            releaseName?.takeIf { it.isNotBlank() && it != version }?.let { append("\n${Res.t(R.string.release_name_line, it)}") }
            append("\n")
            if (allNames.isEmpty()) append(Res.t(R.string.csv_76f9f3b3df))
            else append("${Res.t(R.string.release_files, allNames.size)}\n$fileLines$more")
            append("\n\n${Res.t(R.string.release_open)}")
        }
        val title = if (isAssetUpdate) Res.t(R.string.release_asset_title, repo)
        else Res.t(R.string.release_new_title, version, repo)
        val content = when {
            assets.isEmpty() -> Res.t(R.string.release_no_asset, repo, version)
            allNames.isEmpty() -> Res.t(R.string.release_count, repo, version, assets.size)
            assets.size == 1 -> Res.t(R.string.release_one, version, repo, "${allNames.first()} · ${fmtBytes(ctx, assets.first().size)}")
            else -> Res.t(R.string.release_many, version, assets.size, allNames.first())
        }
        val id = ("release:$repo:$version").hashCode()
        val pi = contentIntent(ctx, route, id)
        val builder = NotificationCompat.Builder(ctx, CH_RELEASE)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(title)
            .setContentText(content)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setContentIntent(pi)
            .addAction(R.drawable.ic_small, Res.t(R.string.csv_d9df588c3a), pi)
        AvatarIcon.bitmap(ctx, avatarUrl)?.let { builder.setLargeIcon(it) }

        val apk = assets.firstOrNull {
            it.name.endsWith(".apk", true) && !it.browser_download_url.isNullOrBlank()
        }
        if (!isAssetUpdate && apk != null) {
            val dl = Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra("notif_download_url", apk.browser_download_url.orEmpty())
                putExtra("notif_download_name", apk.name)
                putExtra("notif_download_repo", repo)
                putExtra("notif_download_release", version)
            }
            val dlPi = PendingIntent.getActivity(
                ctx, ("release-dl:$repo:${apk.name}").hashCode(), dl,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            builder.addAction(R.drawable.ic_small, Res.t(R.string.csv_81d8d65d93), dlPi)
        }
        safeNotify(ctx, builder.build(), id)
    }

    fun downloadStart(name: String) { canceledIds.remove(name.hashCode()) }

    fun downloadStatus(ctx: Context, name: String, status: String, route: String? = null) {
        if (name.hashCode() in canceledIds) return
        val n = NotificationCompat.Builder(ctx, CH_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(Res.t(R.string.dyn_be5bcb07ca, name))
            .setContentText(downloadStatusText(status))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent(ctx, route, name.hashCode()))
            .build()
        safeNotify(ctx, n, name.hashCode())
    }

    fun downloadProgress(ctx: Context, name: String, progress: Int, status: String = "下载中",
                         done: Long = 0L, total: Long = 0L, route: String? = null) {
        if (name.hashCode() in canceledIds) return
        val doneText = fmtBytes(ctx, done)
        val sizeLine = if (total > 0) {
            val left = (total - done).coerceAtLeast(0L)
            Res.t(R.string.download_left, doneText, fmtBytes(ctx, total), fmtBytes(ctx, left))
        } else {
            Res.t(R.string.dyn_9703228c41, doneText)
        }
        val n = NotificationCompat.Builder(ctx, CH_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(Res.t(R.string.dyn_be5bcb07ca, name))
            .setContentText(if (total > 0) Res.t(R.string.download_progress_line, progress, doneText, fmtBytes(ctx, total)) else Res.t(R.string.download_done_line, doneText))
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (total > 0) "${downloadStatusText(status)} · ${Res.t(R.string.download_progress_line, progress, doneText, fmtBytes(ctx, total))}\n$sizeLine" else "${downloadStatusText(status)}\n$sizeLine"))
            .setProgress(100, progress, total <= 0)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(contentIntent(ctx, route, name.hashCode()))
            .build()
        safeNotify(ctx, n, name.hashCode())
    }

    private fun fmtBytes(ctx: Context, bytes: Long): String =
        android.text.format.Formatter.formatShortFileSize(ctx, bytes.coerceAtLeast(0L))

    fun downloadDone(ctx: Context, name: String, path: String, publicPath: String? = null) {
        canceledIds.remove(name.hashCode())
        val isApk = name.lowercase().endsWith(".apk") || name.lowercase().contains(".apk.")
        val isMedia = name.substringAfterLast('.', "").lowercase() in
            setOf("png", "jpg", "jpeg", "webp", "gif", "bmp", "mp4", "mkv", "mov", "webm", "avi", "3gp")
        // 点通知先回到 App 校验文件是否还在：已删除/已取消就提示，不会弹安装器或播放器。
        // 校验通过后 APK 走系统安装器，图片/视频走 App 内预览，其他文件交给系统打开。
        val open = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_file", path)
        }
        val openPi = PendingIntent.getActivity(ctx, name.hashCode(), open,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val action = when {
            isApk -> Res.t(R.string.action_install)
            isMedia -> Res.t(R.string.action_open)
            else -> Res.t(R.string.csv_bac89b1f43)
        }
        val tip = when {
            isApk -> Res.t(R.string.tap_install, name)
            isMedia -> Res.t(R.string.tap_open, name)
            else -> Res.t(R.string.tap_open_share, name)
        }
        val builder = NotificationCompat.Builder(ctx, CH_DOWNLOAD_DONE)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(if (isApk) Res.t(R.string.csv_d42960ffa4) else Res.t(R.string.csv_1e38f6d1b4))
            .setContentText(tip)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name\n${Res.t(R.string.saved_to, publicPath ?: path)}\n$tip"))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setContentIntent(openPi)
            .addAction(R.drawable.ic_small, action, openPi)
        // 通知大图标直接用刚下载文件自己的图标：安装包显示真实 App 图标（含 xapk/apks/apkm），
        // 图片和视频显示封面/首帧。取不到就不设大图标，通知照常弹出，绝不为图标拖慢完成提示。
        runCatching {
            val f = java.io.File(path)
            if (f.isFile && com.luogen.ghpro.util.FileThumb.hasThumb(f.name)) {
                com.luogen.ghpro.util.FileThumb.bitmap(ctx, f, 192)?.let { builder.setLargeIcon(it) }
            }
        }
        safeNotify(ctx, builder.build(), name.hashCode())
    }

    /** 删除记录/删除文件后撤掉对应通知；通知栏里的一条已经不存在，就不能再被点开。 */
    fun clearDownload(ctx: Context, name: String) {
        val id = name.hashCode()
        canceledIds.remove(id)
        runCatching { NotificationManagerCompat.from(ctx).cancel(id) }
    }


    fun downloadFailed(ctx: Context, name: String, reason: String) {
        canceledIds.remove(name.hashCode())
        val n = NotificationCompat.Builder(ctx, CH_DOWNLOAD_DONE)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(Res.t(R.string.csv_65e200d30c))
            .setContentText(name)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name\n$reason"))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setContentIntent(contentIntent(ctx, "downloads", name.hashCode()))
            .build()
        safeNotify(ctx, n, name.hashCode())
    }

    fun downloadCanceled(ctx: Context, name: String) {
        canceledIds.add(name.hashCode())
        // 用同一个通知 id 覆盖掉还在转圈的“正在下载”，再变成一条可读的“已取消下载”。
        // 这样用户从下载管理取消后，通知栏不会继续显示一个永远不会完成的任务。
        val n = NotificationCompat.Builder(ctx, CH_DOWNLOAD_DONE)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(Res.t(R.string.csv_8b228e0ba9))
            .setContentText(name)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$name\n${Res.t(R.string.download_canceled_body)}"))
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(contentIntent(ctx, "downloads", name.hashCode()))
            .build()
        // 先撤掉低优先级进度通知，再用完成渠道发“已取消”，避免通知渠道不切换。
        runCatching { NotificationManagerCompat.from(ctx).cancel(name.hashCode()) }
        safeNotify(ctx, n, name.hashCode())
    }

    fun serviceNotification(ctx: Context, text: String): Notification =
        NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(Res.t(R.string.csv_9d775b42e0))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setContentIntent(contentIntent(ctx))
            .build()

    /** 语言切换后立即刷新常驻监听通知；旧通知不会等下一次后台同步才变语言。 */
    fun refreshServiceNotification(ctx: Context) {
        safeNotify(ctx, serviceNotification(ctx, Res.t(R.string.watch_listening)), 1001)
    }

    private fun safeNotify(ctx: Context, n: Notification, id: Int) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (e: SecurityException) { }
    }

}
