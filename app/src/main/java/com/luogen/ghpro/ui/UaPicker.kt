package com.luogen.ghpro.ui

import android.webkit.WebView
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Cfg

/** 内置 WebView 可用的预设 UA。 */
object UaPresets {
    const val android = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
    const val desktop = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    const val ios = "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Mobile/15E148 Safari/604.1"
}

/** 选择 UA 模式；选自定义时弹出输入框。切换后更新 WebView 并按当前地址立即重新加载。 */
@Composable
fun UaPickerDialog(web: WebView?, onDismiss: () -> Unit) {
    var mode by remember { mutableStateOf(Cfg.uaMode) }
    var custom by remember { mutableStateOf(Cfg.customUa) }
    var editingCustom by remember { mutableStateOf(mode == "custom") }

    fun apply(m: String, ua: String?) {
        Cfg.uaMode = m
        if (m == "custom") { Cfg.customUa = ua ?: "" }
        web?.settings?.userAgentString = when (m) {
            "android" -> UaPresets.android
            "desktop" -> UaPresets.desktop
            "ios" -> UaPresets.ios
            "custom" -> (ua ?: "").takeIf { it.isNotBlank() }
            else -> null
        }
        // 改 UA 后按当前地址重新加载，确保新 UA 真正带上；reload 在部分机型上可能沿用旧请求。
        web?.let { w -> val target = w.url; if (target.isNullOrBlank()) w.reload() else w.loadUrl(target) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(Res.t(R.string.wv_ua_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                UaRow(Res.t(R.string.wv_ua_default), mode == "default") { mode = "default" }
                UaRow(Res.t(R.string.wv_ua_android), mode == "android") { mode = "android" }
                UaRow(Res.t(R.string.wv_ua_desktop), mode == "desktop") { mode = "desktop" }
                UaRow(Res.t(R.string.wv_ua_ios), mode == "ios") { mode = "ios" }
                UaRow(Res.t(R.string.wv_ua_custom), mode == "custom") {
                    mode = "custom"; editingCustom = true
                }
                if (editingCustom || mode == "custom") {
                    OutlinedTextField(
                        value = custom,
                        onValueChange = { custom = it },
                        label = { Text(Res.t(R.string.wv_ua_custom)) },
                        singleLine = false,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                apply(mode, custom)
                onDismiss()
            }) { Text(Res.t(R.string.action_confirm)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(Res.t(R.string.csv_625fb26b4b)) } }
    )
}

@Composable
private fun UaRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.padding(vertical = 4.dp)
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, modifier = Modifier.padding(start = 8.dp))
    }
}
