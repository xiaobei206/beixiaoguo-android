package com.beixiaoguo.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.beixiaoguo.mobile.cast.PhoneDiagnosticReceiver
import com.beixiaoguo.mobile.cast.PhoneDiagnosticReport

@Composable
internal fun DiagnosticsInboxDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var reports by remember(context) { mutableStateOf(PhoneDiagnosticReceiver.readInbox(context)) }
    var selected by remember { mutableStateOf<PhoneDiagnosticReport?>(null) }
    val report = selected
    AlertDialog(
        onDismissRequest = { if (report != null) selected = null else onDismiss() },
        title = { Text(report?.let { "诊断详情 · " + it.sourceName } ?: "诊断收件箱") },
        text = {
            if (report != null) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("${report.sourceVersion} · ${report.receivedAt}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(report.report, modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall)
                }
            } else if (reports.isEmpty()) {
                Text("暂无诊断信息。其他设备可以在同一局域网内发送诊断报告。")
            } else {
                Column(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    reports.forEach { item ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("${item.sourceName} · ${item.sourceVersion}", style = MaterialTheme.typography.titleSmall)
                            Text(item.receivedAt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(item.report.take(180) + if (item.report.length > 180) "…" else "", style = MaterialTheme.typography.bodySmall)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { selected = item }) { Text("查看完整报告") }
                                TextButton(onClick = {
                                    PhoneDiagnosticReceiver.deleteInboxReport(context, item.reportId)
                                    reports = PhoneDiagnosticReceiver.readInbox(context)
                                }) { Text("删除") }
                            }
                        }
                        HorizontalDivider()
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } },
        dismissButton = {
            if (report != null) TextButton(onClick = { selected = null }) { Text("返回列表") }
            else if (reports.isNotEmpty()) TextButton(onClick = {
                PhoneDiagnosticReceiver.clearInbox(context)
                reports = emptyList()
            }) { Text("清空全部") }
        },
    )
}
