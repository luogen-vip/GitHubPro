package com.luogen.ghpro.ui

import android.content.ClipData
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.res.stringResource
import com.luogen.ghpro.R
import com.google.gson.JsonObject
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.User
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private class DeviceState(
    val deviceCode: String,
    val userCode: String,
    val uri: String,
    val interval: Int
)

/** 固定高度的自定义输入框：不使用 Material 输入框的内部测量/图标槽位，避免输入后把下方布局撑开。 */
@Composable
private fun GhField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    leading: ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    password: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: (() -> Unit)? = null
) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.background)
            .border(1.dp, if (focused) GH.blue else MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
    ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leading != null) {
                Icon(leading, null, Modifier.size(17.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
            }
            Box(Modifier.weight(1f).fillMaxHeight()) {
                if (value.isEmpty()) {
                    Text(
                        placeholder,
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = TextStyle(color = MaterialTheme.colorScheme.onSurface, fontSize = 14.sp),
                    cursorBrush = SolidColor(GH.blue),
                    singleLine = true,
                    maxLines = 1,
                    keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                    visualTransformation = if (password && !showPassword) PasswordVisualTransformation() else VisualTransformation.None,
                    modifier = Modifier
                        .fillMaxSize()
                        .onFocusChanged { focused = it.isFocused }
                )
            }
            if (onTogglePassword != null) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.clip(CircleShape).clickable { onTogglePassword() }.padding(4.dp)
                ) {
                    Icon(
                        if (showPassword) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        Res.t(R.string.csv_3f5f8aa882),
                        Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun FeaturePill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier
            .height(34.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
private fun PrimaryButton(text: String, enabled: Boolean, busy: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(50.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (enabled) GH.blue else MaterialTheme.colorScheme.surfaceVariant)
            .then(if (enabled) Modifier else Modifier.border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp)))
            .clickable(enabled = enabled && !busy) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
        else Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            color = if (enabled) Color.White else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun LoginScreen(onLoggedIn: (User) -> Unit, onLanguageChange: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var token by remember { mutableStateOf(Cfg.loginTokenDraft) }
    var showPwd by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var cid by remember { mutableStateOf(Cfg.oauthClientId ?: "") }
    var tab by remember { mutableStateOf(Cfg.loginTab) }
    var device by remember { mutableStateOf<DeviceState?>(null) }
    var polling by remember { mutableStateOf(false) }

    fun finish(t: String) {
        scope.launch {
            busy = true; err = null; status = ctx.resources.getString(R.string.login_checking)
            try {
                val u = Api.checkToken(t)
                val (_, existed) = Cfg.upsertAccount(u.login, t, u.name, u.avatar_url)
                if (existed) {
                    android.widget.Toast.makeText(ctx, Res.t(R.string.account_already_added), android.widget.Toast.LENGTH_SHORT).show()
                }
                status = ""
                Cfg.loginTokenDraft = ""
                onLoggedIn(u)
            } catch (e: Exception) {
                err = e.message
                status = ""
            } finally { busy = false }
        }
    }

    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0A0D12), MaterialTheme.colorScheme.background, Color(0xFF0A0F16))))
    ) {
        // 右上角淡淡的品牌光晕，让整页不那么“死板”
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(GH.blue.copy(alpha = 0.16f), Color.Transparent),
                    center = Offset(size.width * 0.86f, size.height * 0.04f),
                    radius = size.width * 0.9f
                ),
                radius = size.width * 0.9f,
                center = Offset(size.width * 0.86f, size.height * 0.04f)
            )
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(58.dp))

            // 品牌区
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(58.dp)
                        .clip(RoundedCornerShape(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_fg),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text("GitHub Pro", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(2.dp))
                    Text(stringResource(R.string.login_subtitle), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeaturePill(stringResource(R.string.login_feature_repos), Modifier.weight(1f))
                FeaturePill(stringResource(R.string.login_feature_workflows), Modifier.weight(1f))
                FeaturePill(stringResource(R.string.login_feature_issues_prs), Modifier.weight(1f))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FeaturePill(stringResource(R.string.login_feature_releases), Modifier.weight(1f))
                FeaturePill(stringResource(R.string.login_feature_discussions), Modifier.weight(1f))
                FeaturePill(stringResource(R.string.login_feature_notifications), Modifier.weight(1f))
            }

            // 退出当前账号后，这里列出已保存账号，点头像/名称即可快捷重登；
            // 删掉最后一个账号时列表为空，回到普通登录页。令牌 / 网页授权入口不受影响。
            val savedAccounts = Cfg.accounts
            if (savedAccounts.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.login_saved_accounts), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                savedAccounts.forEach { acc ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.background)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                            .clickable {
                                Cfg.switchAccount(acc.login)
                                UiCache.invalidateAccountScoped()
                                onLoggedIn(User(login = acc.login, name = acc.name, avatar_url = acc.avatar))
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Avatar(acc.avatar, 36, name = acc.login)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(acc.name ?: acc.login, fontSize = 14.sp, maxLines = 1)
                            Text("@" + acc.login, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                        Text(stringResource(R.string.login_quick_signin), fontSize = 12.sp, color = GH.blue)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.language), fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                LanguagePicker(current = Cfg.language, onSelect = onLanguageChange)
            }
            Spacer(Modifier.height(18.dp))

            // 分段切换
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(4.dp)
            ) {
                listOf(stringResource(R.string.login_token_tab), stringResource(R.string.login_oauth_tab)).forEachIndexed { i, label ->
                    val on = tab == i
                    Box(
                        Modifier.weight(1f).height(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (on) GH.blue else Color.Transparent)
                            .clickable {
                                tab = i
                                Cfg.loginTab = i
                                err = null
                                if (i == 1) status = ""
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label, fontSize = 13.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (on) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // 内容卡片
            Column(
                Modifier.fillMaxWidth().wrapContentHeight(),
                verticalArrangement = Arrangement.Top
            ) {
                if (tab == 0) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Key, null, Modifier.size(15.dp), tint = GH.blue)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.login_token_title),
                            modifier = Modifier.weight(1f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.login_recommended), fontSize = 10.sp, color = GH.green)
                    }
                    Spacer(Modifier.height(8.dp))
                    GhField(
                        value = token,
                        onValueChange = { token = it.trim(); Cfg.loginTokenDraft = token },
                        placeholder = stringResource(R.string.login_token_hint),
                        leading = Icons.Filled.Lock,
                        keyboardType = KeyboardType.Password,
                        password = true,
                        showPassword = showPwd,
                        onTogglePassword = { showPwd = !showPwd }
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        stringResource(R.string.login_token_scope),
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    openUrl(ctx, "https://github.com/settings/tokens/new?scopes=repo,workflow,notifications,user,delete_repo,write:discussion&description=GitHub%20Pro")
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.OpenInNew, null, Modifier.size(13.dp), tint = GH.blue)
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.login_generate_token), fontSize = 12.sp, color = GH.blue)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(16.dp))
                    PrimaryButton(stringResource(R.string.sign_in), token.isNotBlank(), busy) { finish(token) }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Key, null, Modifier.size(15.dp), tint = GH.purple)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.login_oauth_title), modifier = Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        stringResource(R.string.login_oauth_intro),
                        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 17.sp
                    )
                    TextButton({ openUrl(ctx, "https://github.com/settings/applications/new") }, contentPadding = PaddingValues(0.dp)) {
                        Text(stringResource(R.string.login_create_oauth), fontSize = 11.sp, color = GH.blue)
                    }
                    Spacer(Modifier.height(14.dp))
                    GhField(
                        value = cid,
                        onValueChange = { cid = it.trim(); Cfg.oauthClientId = it.trim() },
                        placeholder = stringResource(R.string.login_client_id),
                        keyboardType = KeyboardType.Text
                    )
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.fillMaxWidth().height(46.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(if (cid.isNotBlank() && !polling && !busy) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent)
                            .border(1.dp, if (cid.isNotBlank()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .clickable(enabled = cid.isNotBlank() && !busy) {
                                scope.launch {
                                    err = null
                                    polling = false
                                    device = null
                                    try {
                                        val j = Api.startDeviceFlow(cid)
                                        if (j.has("error")) { err = j.get("error").asString; return@launch }
                                        val d = DeviceState(
                                            deviceCode = j.get("device_code").asString,
                                            userCode = j.get("user_code").asString,
                                            uri = j.get("verification_uri_complete")?.asString ?: j.get("verification_uri").asString,
                                            interval = j.get("interval")?.asInt ?: 5
                                        )
                                        device = d
                                        polling = true
                                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                        cm?.setPrimaryClip(ClipData.newPlainText(Res.t(R.string.csv_02ea8bab77), d.userCode))
                                        android.widget.Toast.makeText(ctx, ctx.resources.getString(R.string.device_code_copied, d.userCode), android.widget.Toast.LENGTH_LONG).show()
                                        openUrl(ctx, d.uri)
                                    } catch (e: Exception) { polling = false; err = e.message }
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (polling) stringResource(R.string.login_regenerate) else stringResource(R.string.login_get_device),
                            fontSize = 13.sp,
                            color = if (cid.isNotBlank()) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    device?.let { d ->
                        Spacer(Modifier.height(14.dp))
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.background)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(12.dp))
                                .padding(14.dp)
                        ) {
                            Text(stringResource(R.string.login_enter_code), fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    d.userCode, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace, color = GH.blue, letterSpacing = 3.sp
                                )
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = {
                                    val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                                    cm.setPrimaryClip(ClipData.newPlainText("code", d.userCode))
                                }) { Icon(Icons.Filled.ContentCopy, Res.t(R.string.csv_79d3abe929), Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    stringResource(R.string.login_open_auth), fontSize = 12.sp, color = GH.blue,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                        .clickable { openUrl(ctx, d.uri) }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                )
                                Spacer(Modifier.weight(1f))
                                Text(
                                    stringResource(R.string.login_cancel), fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                                        .clickable { polling = false; device = null }
                                        .padding(vertical = 4.dp, horizontal = 2.dp)
                                )
                            }
                        }
                    }

                    if (polling && device != null) {
                        LaunchedEffect(device) {
                            var interval = device!!.interval
                            while (isActive && polling) {
                                delay(interval * 1000L)
                                if (!polling) break
                                try {
                                    val j: JsonObject = Api.pollDeviceFlow(cid, device!!.deviceCode)
                                    when {
                                        j.has("access_token") -> {
                                            polling = false
                                            finish(j.get("access_token").asString)
                                            break
                                        }
                                        j.get("error")?.asString == "slow_down" -> interval += 5
                                        j.get("error")?.asString == "authorization_pending" -> { }
                                        else -> {
                                            err = j.get("error_description")?.asString ?: j.get("error")?.asString
                                            polling = false
                                        }
                                    }
                                } catch (e: Exception) { err = e.message; polling = false }
                            }
                        }
                    }
                }
            }

            // 状态 / 错误
            if (status.isNotEmpty() || err != null) {
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (err != null) GH.red.copy(alpha = 0.10f) else GH.green.copy(alpha = 0.10f))
                        .border(1.dp, if (err != null) GH.red.copy(alpha = 0.45f) else GH.green.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        err ?: status, fontSize = 12.sp,
                        color = if (err != null) GH.red else GH.green, lineHeight = 17.sp, modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Lock, null, Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.login_security_note),
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, lineHeight = 16.sp
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.app_version, appVersionName(ctx)), fontSize = 10.sp, color = MaterialTheme.colorScheme.outline)
            Spacer(Modifier.height(36.dp))
        }
    }
}
