package com.luogen.ghpro.data

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.luogen.ghpro.MainActivity
import com.luogen.ghpro.R
import java.util.Locale

/**
 * 发行版说明朗读。
 * 文本先清成“能听懂的句子”（去代码块、链接、表格线、Markdown 符号、网址、表情短码），
 * 再按 2500 字分段排队交给系统 TTS；退出页面仍继续。
 *
 * 正在朗读哪一版会同时显示在：①发行版页顶部横幅 ②通知栏常驻通知（带“停止朗读”）。
 * 换一版朗读会直接切到新的，不会叠着读。
 */
object Reader {
    private const val CH_READ = "gh_read"
    private const val NOTIF_ID = 7301
    const val ACTION_STOP = "com.luogen.ghpro.READ_STOP"

    private var tts: TextToSpeech? = null
    private var ready = false
    private var want: String? = null
    private var seq = 0

    /** 正在朗读；UI 直接观察这个值决定按钮文案。 */
    var speaking by mutableStateOf(false)
        private set

    /** 正在朗读的那一版（如“v1.0.126 · luogen-vip/GitHubPro”），没在朗读时为 null。 */
    var nowTitle by mutableStateOf<String?>(null)
        private set

    /** 正在朗读的发行版 id，用于在列表里标出是哪一版。 */
    var nowId by mutableStateOf(-1L)
        private set

    /** 正在朗读的仓库（owner/name），通知点进来直接回到这个仓库。 */
    var nowRepo by mutableStateOf<String?>(null)
        private set

    /** 引擎初始化失败（设备没有可用语音包）时为 true。 */
    var failed by mutableStateOf(false)
        private set

    /** 开始/切换朗读：不管之前读的是什么，直接换成这一段。 */
    fun play(ctx: Context, md: String?, title: String?, id: Long = -1L, repo: String? = null) {
        val clean = readable(md.orEmpty())
        if (clean.isBlank()) return
        stop()
        failed = false
        want = clean
        nowTitle = title
        nowId = id
        nowRepo = repo
        ensure(ctx)
        if (ready) start(clean)
        postNotification(ctx, title)
    }

    /** 同一个按钮再点一次就是停止。 */
    fun toggle(ctx: Context, md: String?, title: String?, id: Long = -1L, repo: String? = null) {
        if (speaking && (id == -1L || id == nowId)) {
            stop()
            return
        }
        play(ctx, md, title, id, repo)
    }

    fun stop() {
        want = null
        speaking = false
        nowTitle = null
        nowId = -1L
        nowRepo = null
        runCatching { tts?.stop() }
        ctxForNotif?.let { cancelNotification(it) }
    }

    private var ctxForNotif: Context? = null

    private fun ensure(ctx: Context) {
        ctxForNotif = ctx.applicationContext
        if (tts != null) return
        val app = ctx.applicationContext
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            failed = !ready
            if (ready) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) {
                        if (utteranceId == "gh-$seq") {
                            speaking = false
                            nowTitle = null
                            nowId = -1L
                            ctxForNotif?.let { cancelNotification(it) }
                        }
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { speaking = false }
                    override fun onError(utteranceId: String?, errorCode: Int) {
                        speaking = false
                        ctxForNotif?.let { cancelNotification(it) }
                    }
                })
                want?.let { start(it) }
            }
        }
    }

    private fun start(text: String) {
        val t = tts ?: return
        want = null
        // 中文占比高就用中文语音，否则用英文语音（说明大多是英文）
        val zh = text.count { it in '\u4e00'..'\u9fff' } * 100 / text.length.coerceAtLeast(1) >= 15
        runCatching { t.language = if (zh) Locale.CHINA else Locale.US }
        runCatching { t.stop() }
        val parts = split(text)
        seq += parts.size
        val last = seq
        parts.forEachIndexed { i, part ->
            t.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "gh-${last - parts.size + 1 + i}")
        }
        speaking = true
    }

    // ---------------- 通知栏：随时看得见在读哪一版，随时能停 ----------------

    private fun postNotification(ctx: Context, title: String?) {
        val nm = NotificationManagerCompat.from(ctx)
        if (!nm.areNotificationsEnabled()) return
        val mgr = ctx.getSystemService(NotificationManager::class.java)
        if (mgr.getNotificationChannel(CH_READ) == null) {
            mgr.createNotificationChannel(
                NotificationChannel(CH_READ, com.luogen.ghpro.ui.Res.t(R.string.rel_channel), NotificationManager.IMPORTANCE_LOW).apply {
                    setShowBadge(false)
                }
            )
        }
        val stop = PendingIntent.getBroadcast(
            ctx, 11,
            Intent(ctx, com.luogen.ghpro.sync.ReadStopReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val open = PendingIntent.getActivity(
            ctx, 12,
            Intent(ctx, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                val rp = nowRepo
                if (!rp.isNullOrBlank()) putExtra("open_repo", rp)
                if (nowId > 0) putExtra("open_release", nowId)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(ctx, CH_READ)
            .setSmallIcon(R.drawable.ic_small)
            .setContentTitle(com.luogen.ghpro.ui.Res.t(R.string.rel_notif_title))
            .setContentText(title ?: "GitHubPro")
            .setStyle(NotificationCompat.BigTextStyle().bigText(title ?: "GitHubPro"))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, com.luogen.ghpro.ui.Res.t(R.string.rel_read_stop), stop)
            .setContentIntent(open)
            .build()
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    private fun cancelNotification(ctx: Context) {
        runCatching { NotificationManagerCompat.from(ctx).cancel(NOTIF_ID) }
    }

    private fun split(t: String): List<String> {
        if (t.length <= 2500) return listOf(t)
        val out = ArrayList<String>()
        var i = 0
        while (i < t.length) {
            var end = minOf(i + 2500, t.length)
            if (end < t.length) {
                val cut = listOf(
                    t.lastIndexOf('\n', end), t.lastIndexOf('。', end), t.lastIndexOf('，', end),
                    t.lastIndexOf(". ", end), t.lastIndexOf('；', end)
                ).max()
                if (cut > i + 400) end = cut + 1
            }
            if (end <= i) end = minOf(i + 2500, t.length)
            out.add(t.substring(i, end))
            i = end
        }
        return out
    }

    /** Markdown → 直接能读的文本：看不见的东西（网址、图片、代码、符号）都不读。 */
    fun readable(md: String): String {
        var s = md
        s = s.replace(Regex("```[\\s\\S]*?```"), "\n")            // 代码块
        s = s.replace(Regex("`[^`\\n]{1,200}`"), " ")             // 行内代码
        s = s.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " ")      // 图片
        s = s.replace(Regex("\\[([^\\]]*)]\\([^)]*\\)"), "$1")    // 链接只留文字
        s = s.replace(Regex("(?i)<(br|p|/p|div|/div|li|/li|tr|/tr)[^>]*>"), "\n")
        s = s.replace(Regex("<[^>]{1,80}>"), " ")
        s = s.replace(Regex("(?i)\\bhttps?://\\S+"), " ")         // 网址不读
        s = s.replace(Regex("(?m)^\\s{0,3}#{1,6}\\s*"), "")        // 标题井号
        s = s.replace(Regex("(?m)^\\s*[-*+]\\s+"), "")            // 无序列表符号
        s = s.replace(Regex("(?m)^\\s*\\d+[.)]\\s+"), "")         // 有序列表编号
        s = s.replace(Regex("(?m)^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$"), "") // 表格分隔行
        s = s.replace(Regex("(?m)^\\s*>\\s?"), "")                 // 引用符
        s = s.replace(Regex("(?<!\\w):[a-z0-9_+\\-]{2,40}:(?!\\w)"), " ") // 表情短码不读
        s = s.replace(Regex("[*_~`^|<>]+"), " ")
        s = s.replace(Regex("[ \\t\\x0B\\f\\r]{2,}"), " ")
        s = s.replace(Regex("\\n{2,}"), "\n")
        s = s.replace(Regex("[ \\t]+\\n"), "\n")
        return s.trim()
    }
}
