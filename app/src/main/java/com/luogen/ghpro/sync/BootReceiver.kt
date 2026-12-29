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
import kotlinx.coroutines.launch

/**
 * 开机 / 安装更新后把「后台实时监听」拉回来。
 *
 * 此前工程里完全没有 BOOT_COMPLETED 接收器，前台服务只在 MainActivity 进入前台时启动，
 * 于是手机重启后常驻通知消失、也不再监听，必须手动点开 App。
 *
 * 三条命一起兜（这套写法已在同机型的缘由邮箱上验证可开机自启）：
 *  1) 广播里**立刻同步**发出启动请求，不延迟 —— BOOT_COMPLETED / MY_PACKAGE_REPLACED
 *     属于 Android 12+ 允许从后台启动前台服务的官方豁免场景，越早发越稳；
 *  2) 紧接着挂一个 8 秒后的精确闹钟再补一次：开机瞬间系统繁忙，第一次常被吞掉；
 *     **精确闹钟触发的广播同样在豁免清单里**，所以第二次基本都能成；
 *  3) 之后由 12 分钟的看门狗循环续命。
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val app = ctx.applicationContext
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != "android.intent.action.QUICKBOOT_POWERON" &&
            action != "com.htc.intent.action.QUICKBOOT_POWERON"
        ) return

        // 用户关掉了监听，或没登录：什么都不做，顺手把心跳也撤掉，不占唤醒。
        // 先记一笔「广播确实到了」——排查时这一条比什么都重要：
        // 设置页里时间没变，就说明系统压根没送广播，而不是我们的服务起不来。
        Cfg.markBootSeen()
        if (!Cfg.watchEnabled || Cfg.token.isNullOrBlank()) {
            WatchGuard.cancel(app)
            return
        }

        // 1) 立刻发，不等 —— 这是豁免窗口，拖到协程里反而可能错过。
        val ok = WatchService.start(app, "boot")
        Cfg.watchBootStart = if (ok) "ok" else "fail"
        // 2) 8 秒后精确闹钟补一次（第一次被吞 / 服务随后被杀都能救）。
        WatchGuard.schedule(app, 8_000L)

        // 3) 顺手补一次同步：停机期间漏掉的提及/指派/工作流结果尽快弹出来。
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            runCatching { SyncEngine.syncOnce(app, true) }
        }
    }
}

/**
 * 心跳：AlarmManager 闹钟链保证「服务没了能被发现并拉回来」。
 *
 * 关键点：能用精确闹钟就一定用 setExactAndAllowWhileIdle。
 * Android 12+ 的后台启动前台服务限制里，明确把「由精确闹钟触发的广播」列为豁免场景；
 * 非精确的 setAndAllowWhileIdle 不享受这个豁免，拉服务会被系统静默拒绝 ——
 * 之前正是踩了这个坑，心跳排了却永远起不来。
 */
object WatchGuard {
    private const val ACTION = "com.luogen.ghpro.WATCH_HEARTBEAT"
    private const val REQ = 0x6A11

    /** 看门狗心跳间隔。 */
    const val INTERVAL_MS = 12 * 60 * 1000L

    fun schedule(ctx: Context, delayMs: Long = INTERVAL_MS) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val at = System.currentTimeMillis() + delayMs.coerceAtLeast(1_000L)
        val pi = pending(ctx)
        runCatching {
            val exactAllowed = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
            if (exactAllowed) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                // 没拿到精确闹钟权限（Android 14 起新装应用默认不给）：退化成宽松闹钟，
                // 至少还有开机自启与系统 START_STICKY 两条命。
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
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

/** 心跳到点：开关与令牌都在、服务却不在跑，就把它拉回来；拉不动就停链，不空转耗电。 */
class WatchGuardReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent?) {
        val app = ctx.applicationContext
        if (!Cfg.watchEnabled || Cfg.token.isNullOrBlank()) {
            WatchGuard.cancel(app)
            return
        }
        // 进程刚被唤醒时 running 一定是 false；进程活着且服务在跑则只续排，不重复拉起。
        if (!WatchService.running.value) {
            if (!WatchService.start(app, "guard")) {
                // 系统明确拒绝（被当成"后台启动前台服务"）：继续排只会每 12 分钟白唤醒一次，
                // 直接断链。用户下次打开 App 时 MainActivity 会重新排上。
                WatchGuard.cancel(app)
                return
            }
        }
        WatchGuard.schedule(app)
    }
}
