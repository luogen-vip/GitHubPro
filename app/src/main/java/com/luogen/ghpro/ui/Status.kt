package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import android.widget.Toast
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.WavingHand
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luogen.ghpro.data.Api
import com.luogen.ghpro.data.Bus
import com.luogen.ghpro.data.Cfg
import com.luogen.ghpro.data.OrgSummary
import com.luogen.ghpro.data.UserStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

private val statusPresets = listOf("💬", "🏠", "🏢", "🚀", "🎯", "💤", "🍜", "🎮", "📚", "🛠️", "🧪", "👀", "✅", "🔥", "❤️", "☕")

/** GitHub 状态只接受一个 emoji（或 :shortcode:）；文字/数字会被服务端忽略，必须在保存前拦截。 */
private fun isStatusEmoji(raw: String): Boolean {
    val t = raw.trim()
    if (t.isEmpty() || t.length > 20) return false
    if (Regex("^:[a-zA-Z0-9_+\\-]+:$").matches(t)) return true
    var hasEmoji = false
    var i = 0
    while (i < t.length) {
        val cp = t.codePointAt(i)
        val next = if (i + Character.charCount(cp) < t.length) t.codePointAt(i + Character.charCount(cp)) else -1
        // 字母绝对不行；数字只有组成 keycap（1️⃣）时才允许。
        if (Character.isLetter(cp)) return false
        if (Character.isDigit(cp) && next != 0xFE0F && next != 0x20E3) return false
        if (cp in 0x1F000..0x1FAFF || cp in 0x2600..0x27BF || cp in 0x2B00..0x2BFF ||
            cp in 0x1F1E6..0x1F1FF || cp == 0xFE0F || cp == 0x200D || cp == 0x20E3 ||
            cp in 0x2190..0x21FF || cp in 0x2300..0x23FF) hasEmoji = true
        i += Character.charCount(cp)
    }
    return hasEmoji
}

@Composable
fun MyStatusCard() {
    val ver by Bus.statusPoke.collectAsState()
    var show by remember { mutableStateOf(false) }
    val hasStatus = remember(ver) { myStatusLine() != null }
    val myStatus = remember(ver) {
        UserStatus(Cfg.statusEmoji, Cfg.statusMessage, Cfg.statusBusy, Cfg.statusExpiresAt,
            Cfg.statusOrgId, Cfg.statusOrgLogin, Cfg.statusOrgName)
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.WavingHand, null, Modifier.size(18.dp), tint = GH.blue)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(Res.t(R.string.csv_f615678eae), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    StatusLine(
                        status = myStatus,
                        emptyText = Res.t(R.string.csv_b4bf2cb453),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                TextButton(onClick = { show = true }) { Text(if (hasStatus) Res.t(R.string.csv_8347a927c0) else Res.t(R.string.csv_e366ccf155), fontSize = 12.sp) }
            }
            Text(Res.t(R.string.csv_1ec119dc32),
                fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
        }
    }

    if (show) {
        StatusDialog(onClose = { show = false })
    }
}

@Composable
private fun StatusDialog(onClose: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var emoji by remember { mutableStateOf(prettyStatusEmoji(Cfg.statusEmoji)) }
    var emojiErr by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf(Cfg.statusMessage.orEmpty()) }
    var busy by remember { mutableStateOf(Cfg.statusBusy) }
    var expireHours by remember {
        val left = Cfg.statusExpiresAt?.let { raw ->
            runCatching { Duration.between(Instant.now(), Instant.parse(raw)).toHours() }.getOrNull()
        }
        mutableStateOf(when {
            left == null -> 0
            left <= 0 -> 0
            left <= 2 -> 1
            left <= 6 -> 4
            left <= 30 -> 24
            else -> 168
        })
    }
    var saving by remember { mutableStateOf(false) }
    var visibility by remember { mutableStateOf(if (Cfg.statusOrgId.isNullOrBlank()) 0 else 1) }
    var selectedOrg by remember { mutableStateOf(Cfg.statusOrgId) }
    var orgs by remember { mutableStateOf<List<OrgSummary>>(emptyList()) }
    var orgErr by remember { mutableStateOf<String?>(null) }
    var loadingOrgs by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        loadingOrgs = true
        runCatching { Api.myOrganizations() }
            .onSuccess {
                orgs = it
                if (selectedOrg.isNullOrBlank()) selectedOrg = it.firstOrNull()?.id
            }
            .onFailure { orgErr = it.message }
        loadingOrgs = false
    }

    val preview = buildString {
        if (emoji.isNotBlank()) append(emoji)
        if (message.isNotBlank()) { if (isNotEmpty()) append(" "); append(message.trim()) }
        if (busy) { if (isNotEmpty()) append(" · "); append(Res.t(R.string.csv_0f187d38e5)) }
        if (isEmpty()) append(Res.t(R.string.csv_df16968550))
    }

    AlertDialog(
        onDismissRequest = { if (!saving) onClose() },
        title = { Text(Res.t(R.string.csv_3598b3811a), fontSize = 17.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                Text(preview, fontSize = 18.sp, color = GH.blue, modifier = Modifier.padding(bottom = 8.dp))

                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    statusPresets.forEach { e ->
                        FilterChip(selected = emoji == e, onClick = { emoji = e }, label = { Text(e, fontSize = 16.sp) },
                            modifier = Modifier.padding(end = 5.dp))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(emoji, { emoji = it.take(20); if (emojiErr != null) emojiErr = null }, Modifier.width(96.dp),
                        label = { Text(Res.t(R.string.csv_60d4e1905a)) }, singleLine = true,
                        isError = emojiErr != null)
                    Spacer(Modifier.width(8.dp))
                    OutlinedTextField(message, { message = it.take(80) }, Modifier.weight(1f),
                        label = { Text(Res.t(R.string.csv_6bde64ce53)) }, singleLine = true)
                }
                if (emojiErr != null) {
                    Text(emojiErr!!, fontSize = 10.sp, color = GH.red, modifier = Modifier.padding(top = 3.dp))
                }
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(Res.t(R.string.csv_406c435935), fontSize = 12.sp)
                        Text(Res.t(R.string.csv_f1618938b1), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = busy, onCheckedChange = { busy = it })
                }
                Text(Res.t(R.string.csv_2098cd66d9), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                    listOf(0 to Res.t(R.string.csv_0ae2c2251a), 1 to Res.t(R.string.csv_7a3bc120a0), 4 to Res.t(R.string.csv_b54746a436), 24 to Res.t(R.string.csv_800dfdd902), 168 to Res.t(R.string.csv_7252058021)).forEach { (h, label) ->
                        FilterChip(selected = expireHours == h, onClick = { expireHours = h }, label = { Text(label, fontSize = 11.sp) },
                            modifier = Modifier.padding(end = 5.dp))
                    }
                }
                Text(Res.t(R.string.csv_a496394d4d), fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(selected = visibility == 0, onClick = { visibility = 0 },
                        label = { Text(Res.t(R.string.csv_dbe48d4698), fontSize = 11.sp) }, modifier = Modifier.padding(end = 5.dp))
                    FilterChip(selected = visibility == 1, onClick = {
                        visibility = 1
                        if (selectedOrg.isNullOrBlank()) selectedOrg = orgs.firstOrNull()?.id
                    }, label = { Text(Res.t(R.string.csv_fbb96459b2), fontSize = 11.sp) })
                }
                if (visibility == 1) {
                    when {
                        loadingOrgs -> Text(Res.t(R.string.csv_ed59f3095d), fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        orgs.isEmpty() -> Text(
                            if (orgErr.isNullOrBlank()) Res.t(R.string.csv_4aa2272139)
                            else Res.t(R.string.dyn_87bbdf91f4, orgErr),
                            fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Row(Modifier.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                            orgs.forEach { o ->
                                FilterChip(selected = selectedOrg == o.id, onClick = { selectedOrg = o.id },
                                    label = { Text(o.name?.takeIf { it.isNotBlank() } ?: o.login, fontSize = 11.sp) },
                                    modifier = Modifier.padding(end = 5.dp))
                            }
                        }
                    }
                    if (!orgErr.isNullOrBlank()) {
                        Text(orgErr!!, fontSize = 10.sp, color = GH.red, modifier = Modifier.padding(top = 3.dp))
                    }
                    Text(Res.t(R.string.csv_afb5f8e4fc),
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 3.dp))
                } else {
                    Text(Res.t(R.string.csv_c4137c862c),
                        fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                Text(Res.t(R.string.csv_e492f6257b),
                    fontSize = 9.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = {
            TextButton(enabled = !saving, onClick = {
                val e = emoji.trim()
                if (e.isNotBlank() && !isStatusEmoji(e)) {
                    emojiErr = Res.t(R.string.csv_cf7d240113)
                    Toast.makeText(ctx, emojiErr!!, Toast.LENGTH_LONG).show()
                    return@TextButton
                }
                emoji = e
                emojiErr = null
                val previous = UserStatus(Cfg.statusEmoji, Cfg.statusMessage, Cfg.statusBusy, Cfg.statusExpiresAt,
                    Cfg.statusOrgId, Cfg.statusOrgLogin, Cfg.statusOrgName)
                val exp = if (expireHours <= 0) null else Instant.now().plus(Duration.ofHours(expireHours.toLong())).toString()
                val org = if (visibility == 1) orgs.firstOrNull { it.id == selectedOrg } else null
                if (visibility == 1 && org == null) {
                    orgErr = Res.t(R.string.csv_c558e93eeb)
                    Toast.makeText(ctx, Res.t(R.string.csv_c558e93eeb), Toast.LENGTH_SHORT).show()
                    return@TextButton
                }
                saving = true
                // 先本地立即生效，再写服务端；失败会恢复原样，不会假装成功。
                Cfg.saveStatus(UserStatus(emoji, message.trim(), busy, exp, org?.id, org?.login, org?.name))
                Bus.statusChanged()
                scope.launch {
                    try {
                        val msg = message.trim()
                        val clearing = emoji.isBlank() && msg.isBlank() && !busy
                        val real = Api.changeMyStatus(emoji, msg, busy, exp, org?.id)
                        if (!clearing && real == null) {
                            throw java.io.IOException(Res.t(R.string.csv_9309c5a5f3))
                        }
                        // 不拿 mutation 的返回值直接当成功：再读一次 viewer.status，确认服务端真的保存了。
                        var confirmed = Api.myStatus()
                        if (confirmed == null && !clearing) {
                            delay(700)
                            confirmed = Api.myStatus()
                                ?: Cfg.login?.takeIf { it.isNotBlank() }?.let { runCatching { Api.userStatus(it) }.getOrNull() }
                        }
                        val ok = if (clearing) {
                            confirmed == null || ((confirmed.emoji ?: "").isBlank() && (confirmed.message ?: "").isBlank() && !confirmed.limitedAvailability)
                        } else {
                            confirmed != null && (confirmed.emoji ?: "") == emoji &&
                                (confirmed.message ?: "") == msg &&
                                confirmed.limitedAvailability == busy &&
                                (org == null || confirmed.organizationId == org.id)
                        }
                        if (!ok) throw java.io.IOException(Res.t(R.string.csv_de880be231))
                        Cfg.saveStatus(if (clearing) null else confirmed)
                        Bus.statusChanged()
                        val visible = confirmed?.organizationLogin
                        Toast.makeText(ctx, if (visible.isNullOrBlank()) Res.t(R.string.csv_1b84618651) else Res.t(R.string.dyn_307e56f2f9, visible), Toast.LENGTH_SHORT).show()
                        onClose()
                    } catch (e: Exception) {
                        Cfg.saveStatus(previous)
                        Bus.statusChanged()
                        Toast.makeText(ctx, Res.t(R.string.dyn_6cc240886c, e.message), Toast.LENGTH_LONG).show()
                    } finally { saving = false }
                }
            }) { Text(if (saving) Res.t(R.string.csv_9b5d32d18c) else Res.t(R.string.csv_be5fbbe34c)) }
        },
        dismissButton = {
            Row {
                if (!Cfg.statusMessage.isNullOrBlank() || !Cfg.statusEmoji.isNullOrBlank() || Cfg.statusBusy) {
                    TextButton(enabled = !saving, onClick = {
                        saving = true
                        val previous = UserStatus(Cfg.statusEmoji, Cfg.statusMessage, Cfg.statusBusy, Cfg.statusExpiresAt,
                            Cfg.statusOrgId, Cfg.statusOrgLogin, Cfg.statusOrgName)
                        Cfg.saveStatus(null); Bus.statusChanged()
                        scope.launch {
                            try {
                                Api.changeMyStatus("", "", false, null)
                                // 清理也要回读确认；不能再出现“提示成功但 GitHub 还有状态”。
                                delay(500)
                                val still = Api.myStatus()
                                val gone = still == null || ((still.emoji ?: "").isBlank() && (still.message ?: "").isBlank() && !still.limitedAvailability)
                                if (!gone) throw java.io.IOException(Res.t(R.string.csv_669a36d0c6))
                                Cfg.saveStatus(null); Bus.statusChanged()
                                Toast.makeText(ctx, Res.t(R.string.csv_6b809c1c39), Toast.LENGTH_SHORT).show()
                                onClose()
                            } catch (e: Exception) {
                                Cfg.saveStatus(previous); Bus.statusChanged()
                                Toast.makeText(ctx, Res.t(R.string.dyn_340685d378, e.message), Toast.LENGTH_LONG).show()
                            } finally { saving = false }
                        }
                    }) { Text(Res.t(R.string.csv_4403fca0c0), fontSize = 12.sp) }
                }
                TextButton(enabled = !saving, onClick = onClose) { Text(Res.t(R.string.csv_625fb26b4b)) }
            }
        }
    )
}

@Composable
fun AvatarCard() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var avatar by remember { mutableStateOf(Cfg.avatar) }
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(avatar, 48, name = Cfg.userName ?: Cfg.login)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(Res.t(R.string.csv_4c50eef3bd), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(Res.t(R.string.csv_ebf7bd8387),
                        fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
            Column(Modifier.fillMaxWidth()) {
                TextButton(enabled = !refreshing, modifier = Modifier.fillMaxWidth(), onClick = {
                    refreshing = true
                    scope.launch {
                        try {
                            val me = Api.me()
                            val base = me.avatar_url
                            val bust = if (base.isNullOrBlank()) Cfg.avatar else base + (if (base.contains("?")) "&" else "?") + "cb=" + System.currentTimeMillis()
                            Cfg.userName = me.name ?: Cfg.userName
                            Cfg.avatar = bust
                            avatar = bust
                            UiCache.homeMe = me.copy(avatar_url = bust)
                            Bus.statusChanged()
                            Toast.makeText(ctx, Res.t(R.string.csv_12985c19c4), Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            Toast.makeText(ctx, Res.t(R.string.dyn_3a45878802, e.message), Toast.LENGTH_LONG).show()
                        } finally { refreshing = false }
                    }
                }) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (refreshing) Res.t(R.string.csv_622b1040f2) else Res.t(R.string.csv_6652d13af3),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(modifier = Modifier.fillMaxWidth(), onClick = { openUrl(ctx, "https://github.com/settings/profile") }) {
                    Icon(Icons.Filled.OpenInNew, null, Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(Res.t(R.string.csv_586c0e20df), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
