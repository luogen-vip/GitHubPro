package com.luogen.ghpro.sync

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.luogen.ghpro.data.Cfg
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 开机 / 安装更新后把「后台实时监听」拉回来。
 *
 * 修复的问题：此前工程里根本没有 BOOT_COMPLETED 接收器，前台服务只在 MainActivity
 * 进入前台时启动，于是手机重启后常驻通知消失、也不再监听，必须手动点开 App 才恢复。
 *
 * 为什么这里可以直接 startForegroundService：
 * BOOT_COMPLETED / MY_PACKAGE_REPLACED 属于 Android 12+ 前台服务启动限制的官方豁免场景，
 * 系统允许在这两个广播里从后台启动前台服务。心跳（WatchGuard）那条路径没有这个豁免，
 * 所以那边只做「尽力尝试 + 失败不抛出」，不假装一定能成。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val app = ctx.applicationContext
        val action = intent?.action ?: return
        // 只认这三种：开机、覆盖安装/更新。其它广播（含伪造的）一律忽略。
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) return

        // 用户关掉了监听，或没登录：什么都不做，顺手把心跳也撤掉，不占唤醒。
        if (!Cfg.watchEnabled || Cfg.token.isNullOrBlank()) {
            WatchGuard.cancel(app)
            return
        }

        WatchGuard.schedule(app)
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                // 开机瞬间系统很忙，先让出一小会儿，再最多补三次。
                delay(if (action == Intent.ACTION_BOOT_COMPLETED) 1_500L else 800L)
                repeat(3) {
                    WatchService.start(app)
                    delay(1_200L)
                    if (WatchService.running.value) return@launch
                }
                // 起不来就交给心跳：60 秒后再试一次，之后由服务自己续排。
                WatchGuard.schedule(app, 60_000L)
            } finally {
                runCatching { pending.finish() }
            }
        }
        // 顺手补一次同步：停机期间漏掉的提及/指派/工作流结果尽快弹出来。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { SyncEngine.syncOnce(app, true) }
        }
    }
}

/**
 * 心跳：用一次性的 AlarmManager 闹钟链保证「服务没了能被发现并拉回来」。
 *
 * 用 setAndAllowWhileIdle 而不是精确闹钟：精确闹钟在 Android 13+ 要额外申请
 * SCHEDULE_EXACT_ALARM 且 14 起默认不给，为了一个心跳去要那个权限不值得。
 * 代价是 Doze 下可能被推迟，所以这里只当兜底，主力仍是开机自启 + 系统 START_STICKY。
 */
object WatchGuard {
    private const val ACTION = "com.luogen.ghpro.WATCH_HEARTBEAT"
    private const val REQ = 0x6A11

    /** 常规心跳间隔。Doze 下 setAndAllowWhileIdle 每 9 分钟才放行一次，15 分钟留足余量。 */
    const val INTERVAL_MS = 15 * 60 * 1000L

    fun schedule(ctx: Context, delayMs: Long = INTERVAL_MS) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(5_000L)
        val pi = pending(ctx)
        runCatching {
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.set(AlarmManager.RTC_WAKEUP, at, pi)
        }
    }

    fun cancel(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        runCatching { am.cancel(pending(ctx)) }
    }

    private fun pending(ctx: Context): PendingIntent {
        val i = Intent(ctx, WatchGuardReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            ctx, REQ, i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}

/** 心跳到点：开关与令牌都在、服务却不在跑，就尽力把它拉回来，并续排下一次。 */
class WatchGuardReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val app = ctx.applicationContext
        if (!Cfg.watchEnabled || Cfg.token.isNullOrBlank()) {
            WatchGuard.cancel(app)
            return
        }
        // 进程刚被唤醒时 running 一定是 false；进程活着且服务在跑则只续排，不重复拉起。
        if (!WatchService.running.value) WatchService.start(app)
        WatchGuard.schedule(app)
    }
}
