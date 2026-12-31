package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.TranslateApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/**
 * 原文和译文共用同一块位置：自动翻译开着时直接显示译文，点“原文”能随时恢复；
 * 翻译失败会把真实错误显示出来，不偷偷回退成假内容。目标语言可直接在这里改。
 *
 * 关键状态全部绑定“这段原文 + 当前目标语言”：切语言后旧译文立刻失效，
 * 不会出现“显示原文”其实是上一次译文的情况。
 */
@Composable
fun TranslateBlock(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    auto: Boolean = Cfg.translateAuto,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    showControls: Boolean = true,
    compact: Boolean = false,
    onTranslated: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null,
    // dense：一行摘要用。翻译开关缩成正文右侧一个小词（原文 / 译文 / 译），
    // 不再单独占一行「原文：德语 → 简体中文」，把高度让给内容本身。
    dense: Boolean = false,
    denseTrailing: (@Composable () -> Unit)? = null
) {
    val scope = rememberCoroutineScope()
    val original = remember(text) { text }
    var target by remember(text, Cfg.translateTarget) { mutableStateOf(Cfg.translateTarget) }
    var result by remember(text, Cfg.translateTarget) { mutableStateOf(TranslateApi.cached(text.trim(), Cfg.translateTarget)) }
    var resultTarget by remember(text, Cfg.translateTarget) { mutableStateOf(if (result != null) Cfg.translateTarget else null) }
    var loading by remember(text, Cfg.translateTarget) { mutableStateOf(false) }
    var error by remember(text, Cfg.translateTarget) { mutableStateOf<String?>(null) }
    var showOriginal by remember(text, Cfg.translateTarget) { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }
    var job by remember(text) { mutableStateOf<Job?>(null) }
    var reqSeq by remember(text) { mutableStateOf(0) }

    val translatable = remember(text) { TranslateApi.isTranslatable(text) }
    val guessed = remember(text) { TranslateApi.guessLanguage(text) }
    val already = guessed != null && TranslateApi.sameLanguage(text, target)
    val same = !translatable || already
    val hasResult = result != null && resultTarget == target

    fun cancel() {
        job?.cancel()
        job = null
        reqSeq++
        loading = false
        error = Res.t(R.string.csv_846bfefe10)
    }

    fun start(to: String) {
        val src = text.trim()
        if (src.isBlank()) return
        if (!TranslateApi.isTranslatable(src)) {
            error = Res.t(R.string.csv_46f59cdcb5)
            loading = false
            return
        }
        if (TranslateApi.sameLanguage(src, to)) {
            result = null
            resultTarget = null
            error = Res.t(R.string.dyn_d665280c61, TranslateApi.label(to))
            loading = false
            return
        }
        job?.cancel()
        val seq = ++reqSeq
        // 切语言时先把旧译文清空，加载期间显示真正的原文，绝不让旧语言冒充新译文。
        result = null
        resultTarget = null
        loading = true
        error = null
        job = scope.launch {
            try {
                val r = withTimeout(180_000L) {
                    TranslateApi.translate(src, to) { partial ->
                        // 不等整段翻完：第一段出来就先替换正文，长文可以边翻边读。
                        scope.launch {
                            if (seq == reqSeq && partial.isNotBlank()) {
                                result = TranslateApi.Result(partial, null, Res.t(R.string.csv_b23f68cb6f))
                                resultTarget = to
                                showOriginal = false
                            }
                        }
                    }
                }
                if (seq == reqSeq) {
                    result = r
                    resultTarget = to
                    showOriginal = false
                    onTranslated?.invoke()
                }
            } catch (e: TimeoutCancellationException) {
                if (seq == reqSeq) {
                    result = null
                    resultTarget = null
                    error = Res.t(R.string.csv_cb227bd937)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                if (seq == reqSeq) error = Res.t(R.string.csv_846bfefe10)
                throw e
            } catch (e: Exception) {
                if (seq == reqSeq) {
                    result = null
                    resultTarget = null
                    error = e.message ?: Res.t(R.string.csv_032ee1e346)
                }
            } finally {
                if (seq == reqSeq) loading = false
            }
        }
    }

    LaunchedEffect(text, auto, target) {
        if (auto && TranslateApi.isTranslatable(text) && text.isNotBlank() && !same && !hasResult) start(target)
    }

    if (picker) {
        LanguagePickerDialog(selected = target, onPick = { code ->
            picker = false
            job?.cancel()
            target = code
            result = null
            resultTarget = null
            showOriginal = false
            error = null
            if (!auto) start(code)
        }, onDismiss = { picker = false })
    }

    SelectionContainer {
    Column(modifier) {
        val detectedNow = if (hasResult) result?.detected?.let { TranslateApi.labelOrNull(it) } else null
        val sourceLabel = when {
            !translatable -> Res.t(R.string.csv_001f28364a)
            detectedNow != null -> detectedNow
            else -> TranslateApi.detectedLabel(text) ?: Res.t(R.string.csv_0375083d8d)
        }
        val controls: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)
            ) {
                val actionSize = if (compact) 9.sp else 10.sp
                val metaSize = if (compact) 8.sp else 9.sp
                val action = when {
                    !translatable -> Res.t(R.string.csv_46f59cdcb5)
                    same -> Res.t(R.string.dyn_fdef69f170, TranslateApi.label(target))
                    loading -> Res.t(R.string.csv_b8bb8388b2)
                    hasResult && showOriginal -> Res.t(R.string.csv_284fd46cb5)
                    hasResult -> Res.t(R.string.csv_7fa213f043)
                    error != null -> Res.t(R.string.csv_132c5cdcce)
                    else -> Res.t(R.string.csv_8b3607d0f4)
                }
                Text(action, fontSize = actionSize,
                    color = if (same || !translatable) MaterialTheme.colorScheme.onSurfaceVariant else GH.blue,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.clickable(enabled = translatable && !same && !loading) {
                        if (hasResult) showOriginal = !showOriginal else start(target)
                    }.padding(horizontal = 1.dp, vertical = 2.dp))
                if (loading) {
                    Text(Res.t(R.string.csv_625fb26b4b), fontSize = actionSize, color = GH.red, maxLines = 1, softWrap = false,
                        modifier = Modifier.clickable { cancel() }.padding(horizontal = 1.dp, vertical = 2.dp))
                }
                Text(Res.t(R.string.dyn_54f2cf9aaf, sourceLabel),
                    fontSize = metaSize, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                Text(Res.t(R.string.dyn_f685f1c099, TranslateApi.label(target)), fontSize = metaSize, color = GH.blue,
                    maxLines = 1, softWrap = false, modifier = Modifier.clickable {
                        job?.cancel()
                        picker = true
                    })
                if (!compact && hasResult && !same) result?.let { r ->
                    val det = TranslateApi.labelOrNull(r.detected)
                    Text((det?.let { Res.t(R.string.dyn_765b662b1a, it) } ?: "") + r.provider, fontSize = metaSize,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, softWrap = false)
                }
            }
        }

        // 发行版说明把翻译控件放在正文上方：展开就能看到，翻完不用再滑到底部找语言。
        if (compact && showControls && text.isNotBlank()) {
            controls()
            if (loading && text.length > 3_000) {
                Text(Res.t(R.string.csv_d25f650744), fontSize = 8.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(5.dp))
        }
        if (dense) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MdInlineText(
                    text = if (same || showOriginal || !hasResult) original else result!!.text,
                    style = style,
                    maxLines = maxLines,
                    overflow = overflow,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                // 有译文时点一下回原文，看原文时点一下回译文；从没翻过就是「译」。
                val denseLabel = when {
                    hasResult && !showOriginal -> Res.t(R.string.repo_tr_src)
                    hasResult -> Res.t(R.string.repo_tr_dst)
                    else -> Res.t(R.string.repo_tr_do)
                }
                Text(denseLabel, fontSize = 9.sp,
                    color = if (hasResult) GH.blue else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.clickable(enabled = translatable && !same && !loading) {
                        if (hasResult) showOriginal = !showOriginal else start(target)
                    }.padding(horizontal = 3.dp, vertical = 1.dp))
                denseTrailing?.invoke()
            }
        } else if (trailing != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                MdInlineText(
                    // 目标语言跟当前原文一致，或者用户点了显示原文，或者旧译文不属于当前目标语言时，
                    // 一律显示最初的原文，绝不拿上一次翻译结果冒充原文。
                    text = if (same || showOriginal || !hasResult) original else result!!.text,
                    style = style,
                    maxLines = maxLines,
                    overflow = overflow,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                trailing()
            }
        } else {
            MdInlineText(
                text = if (same || showOriginal || !hasResult) original else result!!.text,
                style = style,
                maxLines = maxLines,
                overflow = overflow
            )
        }
        // 分段翻译时正文会继续变长；明确告诉用户下面还会补，避免滑到底以为已经没内容。
        if (loading && hasResult && !same) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().padding(top = 4.dp).height(2.dp),
                color = GH.blue
            )
            Text(Res.t(R.string.csv_04caaba557), fontSize = if (compact) 8.sp else 9.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 3.dp))
        }
        if (showControls && text.isNotBlank() && !compact && !dense) {
            Spacer(Modifier.height(3.dp))
            controls()
            if (loading && text.length > 3_000) {
                Text(Res.t(R.string.csv_d25f650744), fontSize = 9.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (showControls && error != null && error != Res.t(R.string.csv_846bfefe10) && !same && translatable) {
            Text(Res.t(R.string.dyn_e9e9580237, error), fontSize = if (compact) 8.sp else 9.sp, color = GH.red,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
    }
}

@Composable
fun LanguagePickerDialog(selected: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Res.t(R.string.csv_d2d62694c1), fontSize = 15.sp) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                items(TranslateApi.langs, key = { it.code }) { l ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(l.code) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(l.label, fontSize = 13.sp, modifier = Modifier.weight(1f))
                        Text(l.code, fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (l.code == selected) Text("  ✓", fontSize = 13.sp, color = GH.blue)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(Res.t(R.string.csv_b15d91274e), fontSize = 12.sp) } }
    )
}
