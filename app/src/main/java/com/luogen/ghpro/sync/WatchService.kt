package com.luogen.ghpro.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.R
import com.luogen.ghpro.ui.Res
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * 前台实时监听服务：即使 App 在后台，也按设定间隔拉取工作流状态与通知，
 * 工作流一结束立刻本地通知。
 *
 * 生命周期要点（修复“关掉再打开后通知栏不再出现、也不再监听”）：
 * 1. 启动请求不再拿内存里的 running 当闸门。以前 running 为 true 就直接 return，
 *    而“关闭”是异步的 stopSelf，用户关掉后马上又开时 running 还没翻回 false，
 *    启动请求被直接吞掉，随后服务才真正销毁 —— 于是永远不再监听，只能杀进程重进。
 * 2. onStartCommand 每次都自检前台通知与轮询协程，实例被复用时也能拉回正常状态。
 * 3. 关闭改为让现存实例自己撤通知、停轮询、结束；没在运行就直接 stopService，
 *    不再靠发 ACTION_STOP（那会在服务未运行时先把它创建出来、弹一下通知再自杀）。
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        running.value = true
        Cfg.watchSvcAt = System.currentTimeMillis()
        // 以前 startForeground 失败就 stopSelf 自杀，于是厂商一拦就是「通知栏没有、监听也没有」。
        // 现在只记录原因，服务继续跑监听：至少功能是活的，同时留下证据。
        Cfg.watchFgState = if (ensureForeground()) "ok" else "fail: ${lastFgError ?: "unknown"}"
        ensureJobs()
    }

    /** 最近一次前台通知失败的原始原因，写进诊断记录用。 */
    private var lastFgError: String? = null

    /** 前台通知是本服务的存活凭据；个别厂商会拒绝，这里兜住异常并留下原因。 */
    private fun ensureForeground(): Boolean = runCatching {
        startForeground(1001, Notifier.serviceNotification(this, Res.t(R.string.watch_listening)))
        true
    }.getOrElse { e ->
        lastFgError = "${e.javaClass.simpleName}: ${e.message}"
        false
    }

    /**
     * 轮询协程必须可重建：实例被复用（只走 onStartCommand 不走 onCreate）、
     * 或上一次 job 因异常提前结束，都由这里把两个轮询重新拉起来。
     */
    private fun ensureJobs() {
        if (job?.isActive == true) return
        job?.cancel()
        job = scope.launch {
            // 通知巡检和全量扫描彻底分开：全量扫描再慢，也不会把通知巡检堵住。
            launch {
                while (isActive) {
                    try {
                        // 单次通知检查最多等 6 秒；网络卡住也绝不拖到下个周期。
                        val changes = withTimeout(6_000L) { SyncEngine.syncNotifications(this@WatchService, true) }
                        running.value = true
                        Cfg.watchLastPoll = System.currentTimeMillis()
                        lastText.value = if (changes.isEmpty()) Res.t(R.string.watch_no_change) else Res.t(R.string.watch_new_changes, changes.size)
                    } catch (e: Exception) {
                        lastText.value = Res.t(R.string.watch_sync_failed, e.message)
                    }
                    // 每轮都续排心跳：进程一旦被清掉，最后一次排的闹钟还能把服务叫回来。
                    WatchGuard.schedule(this@WatchService)
                    delay((Cfg.pollSeconds.coerceIn(1, 300)) * 1000L)
                }
            }
            launch {
                while (isActive) {
                    try {
                        SyncEngine.syncFull(this@WatchService, true)
                        running.value = true
                    } catch (_: Exception) { }
                    delay(30_000L)
                }
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        // 每次显式启动都重新确认前台通知与轮询：关闭后立刻再开启时，
        // 上一次的 stopSelf 可能还没走完，这里能把服务状态拉回来。
        running.value = true
        instance = this
        // 这里不再改写 watchSvcAt：那个时间只代表"服务真的被创建过"，
        // 每次 onStartCommand 都刷新的话，就分不清广播有没有把服务拉起来了。
        Cfg.watchFgState = if (ensureForeground()) "ok" else "fail: ${lastFgError ?: "unknown"}"
        ensureJobs()
        // 起来就先排一次心跳，不必等第一轮轮询结束。
        WatchGuard.schedule(this)
        return START_STICKY
    }

    private fun shutdown() {
        job?.cancel()
        job = null
        running.value = false
        instance = null
        // 用户主动关闭：撤掉心跳，不能让它过一会儿又把服务偷偷拉起来。
        WatchGuard.cancel(this)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { stopSelf() }
    }

    /**
     * 从最近任务里划掉 App：服务本身不停（stopWithTask 默认 false），
     * 但很多 ROM 会顺手清进程，所以这里挂一个 1 秒后的精确闹钟兜底 ——
     * 精确闹钟触发的广播属于「允许从后台启动前台服务」的豁免场景，才能真正把服务叫回来。
     */
    override fun onTaskRemoved(rootIntent: Intent?) {
        if (Cfg.watchEnabled && !Cfg.token.isNullOrBlank()) WatchGuard.schedule(this, 1_000L)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        job?.cancel()
        job = null
        running.value = false
        instance = null
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        // 不是用户主动关的（系统回收 / 低内存杀进程）：60 秒后让心跳尝试拉回来。
        if (Cfg.watchEnabled && !Cfg.token.isNullOrBlank()) WatchGuard.schedule(this, 60_000L)
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.luogen.ghpro.STOP_WATCH"
        val running = MutableStateFlow(false)
        val lastText = MutableStateFlow("")

        /** 现存的活实例；用来区分“直接关掉它”和“它本来就没在运行”。 */
        @Volatile
        private var instance: WatchService? = null

        fun start(ctx: Context, from: String = "app"): Boolean {
            // 故意不判断 running：它只是给界面显示的状态。拿它当闸门，会在“关→立刻开”
            // 时把启动请求吞掉。重复启动本身是安全的：onCreate 只跑一次，onStartCommand 幂等。
            // 返回是否真的把启动请求发出去了：心跳/开机兜底要靠它判断该不该继续续命。
            Cfg.lastStartFrom = from
            var ok = false
            runCatching {
                ContextCompat.startForegroundService(ctx, Intent(ctx, WatchService::class.java))
                ok = true
            }.onFailure {
                running.value = false
                // 启动请求本身就被系统拒了（后台限制）：记下来，设置页能直接看到。
                Cfg.watchFgState = "start-fail: ${it.javaClass.simpleName}: ${it.message}"
            }
            return ok
        }

        fun stop(ctx: Context) {
            running.value = false
            val live = instance
            if (live != null) {
                // 服务正在运行：让它自己撤通知、停轮询、结束，避免“开关显示关了但服务还活着”。
                runCatching { live.stopForeground(STOP_FOREGROUND_REMOVE) }
                runCatching { live.stopSelf() }
            } else {
                // 没在运行：兜底停掉可能残留的实例，不要为了发指令反而把它创建出来。
                runCatching { ctx.stopService(Intent(ctx, WatchService::class.java)) }
            }
        }
    }
}
