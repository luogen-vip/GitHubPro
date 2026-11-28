package com.luogen.ghpro.sync

import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.luogen.ghpro.data.Cfg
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
 */
class WatchService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running.value = true
        startForeground(1001, Notifier.serviceNotification(this, "正在实时监听工作流与通知"))
        job = scope.launch {
            // 通知巡检和全量扫描彻底分开：全量扫描再慢，也不会把 2 秒一次的通知堵住。
            launch {
                while (isActive) {
                    try {
                        // 单次通知检查最多等 6 秒；网络卡住也绝不拖到下个周期。
                        val changes = withTimeout(6_000L) { SyncEngine.syncNotifications(this@WatchService, true) }
                        running.value = true
                        lastText.value = if (changes.isEmpty()) "刚刚同步 · 无新变化" else "发现 ${changes.size} 条新变化"
                    } catch (e: Exception) {
                        lastText.value = "同步失败：${e.message}"
                    }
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
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onDestroy() {
        running.value = false
        job?.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.luogen.ghpro.STOP_WATCH"
        val running = MutableStateFlow(false)
        val lastText = MutableStateFlow("")

        fun start(ctx: Context) {
            val i = Intent(ctx, WatchService::class.java)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun stop(ctx: Context) {
            val i = Intent(ctx, WatchService::class.java).setAction(ACTION_STOP)
            ctx.startService(i)
        }
    }
}
