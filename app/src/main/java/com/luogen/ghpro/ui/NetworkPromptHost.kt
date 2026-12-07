package com.luogen.ghpro.ui

import com.luogen.ghpro.R

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.luogen.ghpro.data.NetChoice
import com.luogen.ghpro.data.NetPrompt
import com.luogen.ghpro.data.NetPromptKind
import com.luogen.ghpro.data.NetPrompts

@Composable
fun NetworkPromptHost(onCancelDownload: (String) -> Unit) {
    val prompt by NetPrompts.current.collectAsState()
    prompt?.let { p ->
        var dontAsk by remember(p.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { /* 必须明确选一个，避免下载一直悬着 */ },
            title = {
                Text(
                    when (p.kind) {
                        NetPromptKind.DOWNLOAD_MOBILE -> Res.t(R.string.csv_cc9e836573)
                        NetPromptKind.BROWSE_MOBILE -> Res.t(R.string.csv_a62c75a3bd)
                        NetPromptKind.NO_NETWORK -> Res.t(R.string.csv_5058b39845)
                    },
                    fontSize = 16.sp, fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column {
                    when (p.kind) {
                        NetPromptKind.DOWNLOAD_MOBILE -> {
                            Text(p.fileName, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                if (p.bytes > 0) Res.t(R.string.dyn_a97b225126, humanSize(p.bytes))
                                else Res.t(R.string.csv_616a276f7d),
                                fontSize = 11.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (p.slow) Text(Res.t(R.string.csv_e177e71b42), fontSize = 11.sp, color = GH.yellow)
                        }
                        NetPromptKind.BROWSE_MOBILE -> {
                            Text(Res.t(R.string.csv_7150c42dcd), fontSize = 11.sp,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        NetPromptKind.NO_NETWORK -> {
                            Text(p.message, fontSize = 11.sp,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text(Res.t(R.string.csv_819cb8d1b3), fontSize = 11.sp,
                                color = GH.green)
                        }
                    }
                    if (p.kind != NetPromptKind.NO_NETWORK) {
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = dontAsk, onCheckedChange = { dontAsk = it })
                            Text(Res.t(R.string.csv_f4800c10ce), fontSize = 10.sp,
                                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    when (p.kind) {
                        NetPromptKind.DOWNLOAD_MOBILE -> NetPrompts.answer(NetChoice.CONTINUE, dontAsk)
                        NetPromptKind.BROWSE_MOBILE -> NetPrompts.answer(NetChoice.CONTINUE, dontAsk)
                        NetPromptKind.NO_NETWORK -> NetPrompts.dismissNoNetwork()
                    }
                }) {
                    Text(
                        when (p.kind) {
                            NetPromptKind.NO_NETWORK -> Res.t(R.string.csv_40084209f3)
                            else -> Res.t(R.string.csv_27ca568be2)
                        }
                    )
                }
            },
            dismissButton = {
                Row {
                    if (p.kind == NetPromptKind.DOWNLOAD_MOBILE) {
                        TextButton(onClick = { NetPrompts.answer(NetChoice.WAIT_WIFI, dontAsk) }) { Text(Res.t(R.string.csv_d9eb2a4639), fontSize = 12.sp) }
                    }
                    TextButton(onClick = {
                        when (p.kind) {
                            NetPromptKind.NO_NETWORK -> {
                                onCancelDownload(p.fileName)
                                NetPrompts.answer(NetChoice.CANCEL)
                            }
                            else -> NetPrompts.answer(NetChoice.CANCEL, dontAsk)
                        }
                    }) {
                        Text(if (p.kind == NetPromptKind.NO_NETWORK) Res.t(R.string.csv_84fac4675b) else Res.t(R.string.csv_625fb26b4b), fontSize = 12.sp, color = GH.red)
                    }
                }
            }
        )
    }
}
