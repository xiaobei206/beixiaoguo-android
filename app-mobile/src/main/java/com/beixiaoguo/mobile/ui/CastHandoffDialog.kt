package com.beixiaoguo.mobile.ui

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.beixiaoguo.domain.WorkDetail
import com.beixiaoguo.mobile.cast.TvDevice
import com.beixiaoguo.mobile.cast.TvDiscovery
import com.beixiaoguo.mobile.cast.TvHandoffClient
import com.beixiaoguo.mobile.cast.TvHandoffException
import com.beixiaoguo.mobile.cast.TvHandoffPayload
import com.beixiaoguo.mobile.cast.TvHandoffResultRecord
import com.beixiaoguo.mobile.cast.RelayDeviceNames
import com.beixiaoguo.player.PlaybackSnapshot
import kotlinx.coroutines.launch

@Composable
internal fun CastHandoffDialog(
    context: Context,
    detail: WorkDetail,
    playback: PlaybackSnapshot,
    onPauseLocal: () -> Unit = {},
    onResumeLocal: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val appContext = context.applicationContext
    val scope = rememberCoroutineScope()
    val discovery = remember(appContext) { TvDiscovery(appContext) }
    var devices by remember { mutableStateOf<List<TvDevice>>(emptyList()) }
    var scanError by remember { mutableStateOf("") }
    var sendingKey by remember { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf("") }

    DisposableEffect(discovery) {
        discovery.start(changed = { devices = it }, failed = { scanError = it })
        onDispose { discovery.stop() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自建投屏 / 接力播放") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("正在播放：" + detail.card.title + " · 第 " + (playback.episodeIndex + 1) + " 集")
                Text(
                    "仅在同一局域网内搜索贝小果/开心果协议接收端和红果 TV 接收端。接力位置按秒级进度传递。",
                    style = MaterialTheme.typography.bodySmall
                )
                if (devices.isEmpty() && scanError.isBlank()) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(10.dp))
                        Text("正在搜索局域网设备…")
                    }
                }
                if (scanError.isNotBlank()) Text(scanError, color = MaterialTheme.colorScheme.error)

                devices.forEach { device ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(device.displayName, style = MaterialTheme.typography.titleSmall)
                            val details = device.detail.ifBlank { if (device.isPhone) "手机接力接收端" else "电视接收端" }
                            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Button(
                            enabled = sendingKey == null,
                            onClick = {
                                val target = device
                                sendingKey = target.key
                                resultMessage = ""
                                val duration = playback.durationMs.coerceAtLeast(0L)
                                val rawPosition = playback.positionMs.coerceAtLeast(0L)
                                val handoffPosition = if (duration > 2_000L && rawPosition >= duration - 1_500L) {
                                    duration - 2_000L
                                } else {
                                    rawPosition
                                }
                                val wasPlaying = playback.isPlaying
                                if (wasPlaying) onPauseLocal()
                                val identityPrefs = appContext.getSharedPreferences("phone_handoff_receiver", Context.MODE_PRIVATE)
                                val payload = TvHandoffPayload(
                                    seriesId = detail.card.id,
                                    episode = (playback.episodeIndex + 1).coerceAtLeast(1),
                                    positionMs = handoffPosition.coerceAtLeast(0L),
                                    seriesTitle = detail.card.title,
                                    senderName = RelayDeviceNames.currentPhoneModel(),
                                    senderDeviceId = identityPrefs.getString("device_id", "").orEmpty(),
                                    senderDeviceType = if (appContext.resources.configuration.smallestScreenWidthDp >= 600) "tablet" else "phone",
                                    senderPlatform = "android",
                                )
                                payload.save(appContext)
                                scope.launch {
                                    try {
                                        val reply = TvHandoffClient.send(target, payload)
                                        if (reply.accepted) {
                                            val message = reply.message.ifBlank { "目标设备已确认接力请求" }
                                            resultMessage = "已收到 " + target.displayName + " 的确认：" + message
                                            TvHandoffResultRecord.save(appContext, target.displayName, payload, true, false, message)
                                            Toast.makeText(appContext, "接力成功：${target.displayName} 已接受播放任务", Toast.LENGTH_LONG).show()
                                            onDismiss()
                                        } else {
                                            val message = reply.message.ifBlank { "目标设备拒绝接力" }
                                            resultMessage = target.displayName + " 拒绝接力：" + message
                                            TvHandoffResultRecord.save(appContext, target.displayName, payload, false, false, message)
                                            if (wasPlaying) onResumeLocal()
                                        }
                                    } catch (error: TvHandoffException) {
                                        resultMessage = error.message ?: "接力请求失败"
                                        TvHandoffResultRecord.save(appContext, target.displayName, payload, false, error.outcomeUnknown, resultMessage)
                                        if (wasPlaying && !error.outcomeUnknown) onResumeLocal()
                                    } catch (error: Exception) {
                                        resultMessage = error.message ?: "接力请求失败"
                                        TvHandoffResultRecord.save(appContext, target.displayName, payload, false, false, resultMessage)
                                        if (wasPlaying) onResumeLocal()
                                    } finally {
                                        sendingKey = null
                                    }
                                }
                            }
                        ) { Text(if (sendingKey == device.key) "连接中" else "接力") }
                    }
                }

                if (devices.isEmpty() && scanError.isNotBlank()) {
                    OutlinedButton(
                        onClick = {
                            scanError = ""
                            discovery.start(changed = { devices = it }, failed = { scanError = it })
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("重新搜索") }
                } else if (devices.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            devices = emptyList()
                            scanError = ""
                            discovery.start(changed = { devices = it }, failed = { scanError = it })
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("重新搜索设备") }
                }
                if (sendingKey != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Spacer(Modifier.width(8.dp))
                        Text("正在发送接力请求并等待设备回执…", style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (resultMessage.isNotBlank()) Text(resultMessage, style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("完成") } }
    )
}
