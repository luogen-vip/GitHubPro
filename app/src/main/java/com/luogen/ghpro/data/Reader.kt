package com.luogen.ghpro.data

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * 发行版说明朗读。
 * 文本先清成“能听懂的句子”（去代码块、链接、表格线、Markdown 符号、网址、表情短码），
 * 再按 2500 字分段排队，交给系统 TTS；页面退出后朗读继续（TTS 在系统侧执行）。
 */
object Reader {
    private var tts: TextToSpeech? = null
    private var ready = false
    private var want: String? = null
    private var seq = 0

    /** 正在朗读；UI 直接观察这个值决定按钮文案。 */
    var speaking by mutableStateOf(false)
        private set

    /** 引擎初始化失败（设备没有可用语音包）时为 true。 */
    var failed by mutableStateOf(false)
        private set

    fun toggle(ctx: Context, md: String?) {
        if (speaking) {
            stop()
            return
        }
        val clean = readable(md.orEmpty())
        if (clean.isBlank()) return
        failed = false
        want = clean
        ensure(ctx)
        if (ready) start(clean)
    }

    fun stop() {
        want = null
        speaking = false
        runCatching { tts?.stop() }
    }

    private fun ensure(ctx: Context) {
        if (tts != null) return
        val app = ctx.applicationContext
        tts = TextToSpeech(app) { status ->
            ready = status == TextToSpeech.SUCCESS
            failed = !ready
            if (ready) {
                tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { speaking = true }
                    override fun onDone(utteranceId: String?) {
                        // 所有分段都读完了才算结束
                        if (utteranceId == "gh-$seq") speaking = false
                    }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { speaking = false }
                    override fun onError(utteranceId: String?, errorCode: Int) { speaking = false }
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
        if (!zh) runCatching { t.setSpeechRate(1.0f) }
        runCatching { t.stop() }
        val parts = split(text)
        seq += parts.size
        val last = seq
        parts.forEachIndexed { i, part ->
            t.speak(part, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "gh-${last - parts.size + 1 + i}")
        }
        speaking = true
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
        s = s.replace(Regex("\\[(x|X| )]"), " ")
        s = s.replace(Regex("[ \\t\\x0B\\f\\r]{2,}"), " ")
        s = s.replace(Regex("\\n{2,}"), "\n")
        s = s.replace(Regex("[ \\t]+\\n"), "\n")
        return s.trim()
    }
}
