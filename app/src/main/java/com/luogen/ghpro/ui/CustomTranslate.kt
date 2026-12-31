package com.luogen.ghpro.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.navigation.NavController
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.CustomEngine
import com.luogen.ghpro.data.EngineStore
import kotlinx.coroutines.launch

/**
 * 自己填的翻译接口：地址、请求体、请求头、响应字段都由用户决定，
 * 可以加多个、随时开关；启用中的接口按顺序轮换，第一个翻出结果的就用它。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CustomTranslateScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf(EngineStore.list()) }
    var editing by remember { mutableStateOf<CustomEngine?>(null) }
    var deleting by remember { mutableStateOf<CustomEngine?>(null) }

    fun persist(list: List<CustomEngine>) {
        EngineStore.save(list)
        items = EngineStore.list()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(Res.t(R.string.ct_title), fontSize = 17.sp) },
                navigationIcon = {
                    IconButton({ nav.popBackStack() }) {
                        Icon(Icons.Filled.ArrowBack, null, Modifier.size(20.dp))
                    }
                },
                colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        }
    ) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad).padding(horizontal = 14.dp)) {
            if (items.isEmpty()) {
                item {
                    Text(Res.t(R.string.ct_empty), fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 18.dp))
                }
            }
            items(items, key = { it.id }) { e ->
                Card(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(e.name.ifBlank { e.url }, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (e.method.equals("POST", true)) "POST" else "GET", fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        SpeedBadge(e)
                        Spacer(Modifier.width(6.dp))
                        Switch(checked = e.enabled, onCheckedChange = { on ->
                            persist(items.map { if (it.id == e.id) it.copy(enabled = on) else it })
                        })
                        IconButton({ editing = e }) { Icon(Icons.Filled.Edit, null, Modifier.size(16.dp)) }
                        IconButton({ deleting = e }) {
                            Icon(Icons.Filled.Delete, null, Modifier.size(16.dp), tint = GH.red)
                        }
                    }
                }
            }
            item {
                OutlinedButton(
                    onClick = { editing = CustomEngine(id = EngineStore.newId()) },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Icon(Icons.Filled.Add, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(Res.t(R.string.ct_add), fontSize = 12.sp)
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    editing?.let { e ->
        EngineDialog(
            initial = e,
            onDismiss = { editing = null },
            onSave = { saved ->
                val old = items.firstOrNull { it.id == saved.id }
                persist(if (old == null) items + saved else items.map { if (it.id == saved.id) saved else it })
                editing = null
            }
        )
    }

    deleting?.let { e ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(e.name.ifBlank { e.url }, fontSize = 15.sp) },
            confirmButton = {
                TextButton(onClick = {
                    persist(items.filterNot { it.id == e.id })
                    deleting = null
                }) { Text(Res.t(R.string.csv_2f4aaddde3), fontSize = 12.sp, color = GH.red) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text(Res.t(R.string.csv_b15d91274e), fontSize = 12.sp) }
            }
        )
    }
}

/** 最近一次测试的耗时：快 / 一般 / 慢，没测过就不显示。 */
@Composable
private fun SpeedBadge(e: CustomEngine) {
    if (e.lastMs <= 0L) return
    val (label, color) = when {
        !e.lastOk -> Res.t(R.string.ct_fail) to GH.red
        e.lastMs < 800 -> Res.t(R.string.ct_fast) to GH.green
        e.lastMs < 2500 -> Res.t(R.string.ct_avg) to GH.yellow
        else -> Res.t(R.string.ct_slow) to GH.red
    }
    Text(
        if (e.lastOk) "$label ${e.lastMs}ms" else label,
        fontSize = 9.sp, color = color, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(4.dp))
            .background(color.copy(alpha = 0.12f)).padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

@Composable
private fun EngineDialog(initial: CustomEngine, onDismiss: () -> Unit, onSave: (CustomEngine) -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var url by remember { mutableStateOf(initial.url) }
    var method by remember { mutableStateOf(initial.method.ifBlank { "GET" }) }
    var body by remember { mutableStateOf(initial.body) }
    var headers by remember { mutableStateOf(initial.headers) }
    var path by remember { mutableStateOf(initial.path) }
    var preset by remember { mutableStateOf(initial.preset) }
    var key1 by remember { mutableStateOf(initial.key1) }
    var key2 by remember { mutableStateOf(initial.key2) }
    var enabled by remember { mutableStateOf(initial.enabled) }
    var testing by remember { mutableStateOf(false) }
    var outcome by remember { mutableStateOf<EngineStore.Outcome?>(null) }
    var lastMs by remember { mutableStateOf(initial.lastMs) }
    var lastOk by remember { mutableStateOf(initial.lastOk) }

    fun outlookReset() { outcome = null; lastMs = 0L; lastOk = false }

    fun current() = initial.copy(
        name = name.trim(), preset = preset, url = url.trim(), method = method,
        body = body, headers = headers, path = path.trim(),
        key1 = key1.trim(), key2 = key2.trim(), enabled = enabled,
        lastMs = lastMs, lastOk = lastOk
    )

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Card(
            Modifier.fillMaxWidth(0.94f),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(Modifier.fillMaxWidth().padding(14.dp).verticalScroll(rememberScrollState())) {
                Text(Res.t(R.string.ct_title), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                // 预设：选好厂商后地址、请求体、取值路径都自动填，只剩密钥要自己填。
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    androidx.compose.material3.FilterChip(
                        selected = preset == "custom",
                        onClick = { preset = "custom"; name = Res.t(R.string.wv_ua_custom) },
                        label = { Text(Res.t(R.string.wv_ua_custom), fontSize = 10.sp) }
                    )
                    EngineStore.presets.forEach { p ->
                        androidx.compose.material3.FilterChip(
                            selected = preset == p.id,
                            onClick = {
                                val filled = EngineStore.applyPreset(current(), p.id)
                                preset = p.id
                                url = filled.url
                                method = filled.method
                                body = filled.body
                                headers = filled.headers
                                path = filled.path
                                // 切换厂商时整条配置一起换，名称也要跟着换，不能停在上一家的名字上
                                name = filled.name
                                outlookReset()
                            },
                            label = { Text(p.label, fontSize = 10.sp) }
                        )
                    }
                }
                val presetNow = EngineStore.preset(preset)
                if (presetNow != null && presetNow.key1Label.isNotBlank()) {
                    OutlinedTextField(
                        value = key1, onValueChange = { key1 = it },
                        label = { Text(presetNow.key1Label, fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                    )
                }
                if (presetNow != null && presetNow.key2Label.isNotBlank()) {
                    OutlinedTextField(
                        value = key2, onValueChange = { key2 = it },
                        label = { Text(presetNow.key2Label, fontSize = 11.sp) },
                        singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text(Res.t(R.string.ct_name), fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text(Res.t(R.string.ct_url), fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                )
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Res.t(R.string.ct_method), fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    listOf("GET", "POST").forEach { m ->
                        androidx.compose.material3.FilterChip(
                            selected = method.equals(m, true),
                            onClick = { method = m },
                            label = { Text(m, fontSize = 11.sp) }
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                }
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    label = { Text(Res.t(R.string.ct_body), fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = headers, onValueChange = { headers = it },
                    label = { Text(Res.t(R.string.ct_headers), fontSize = 11.sp) },
                    modifier = Modifier.fillMaxWidth().height(76.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 11.sp)
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = path, onValueChange = { path = it },
                    label = { Text(Res.t(R.string.ct_path), fontSize = 11.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 12.sp)
                )
                Text(Res.t(R.string.ct_ph), fontSize = 10.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp))
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(Res.t(R.string.ct_enabled), fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(enabled = !testing && url.isNotBlank(), onClick = {
                        testing = true
                        outcome = null
                        val target = Cfg.translateTarget
                        scope.launch {
                            val r = EngineStore.test(current(), target)
                            outcome = r
                            // 结果跟着这条记录一起保存，列表里能直接看到快慢
                            lastMs = r.ms.coerceAtLeast(1L)
                            lastOk = r.ok
                            testing = false
                        }
                    }) { Text(if (testing) "…" else Res.t(R.string.ct_test), fontSize = 11.sp) }
                    Spacer(Modifier.width(10.dp))
                    outcome?.let { o ->
                        val text = if (o.ok) {
                            val sp = when {
                                o.ms < 800 -> Res.t(R.string.ct_fast)
                                o.ms < 2500 -> Res.t(R.string.ct_avg)
                                else -> Res.t(R.string.ct_slow)
                            }
                            "${Res.t(R.string.ct_ok)} · ${o.ms}ms · $sp"
                        } else "${Res.t(R.string.ct_fail)} · ${o.error.orEmpty().take(60)}"
                        Text(text, fontSize = 10.sp,
                            color = if (o.ok) GH.green else GH.red,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                outcome?.takeIf { it.ok }?.sample?.takeIf { it.isNotBlank() }?.let { s ->
                    Text(s.take(120), fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 3.dp))
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(Res.t(R.string.csv_b15d91274e), fontSize = 12.sp) }
                    TextButton(
                        enabled = url.isNotBlank(),
                        onClick = { onSave(current()) }
                    ) { Text(Res.t(R.string.csv_be5fbbe34c), fontSize = 12.sp) }
                }
            }
        }
    }
}
