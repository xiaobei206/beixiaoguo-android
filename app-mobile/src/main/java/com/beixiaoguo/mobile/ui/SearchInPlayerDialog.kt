package com.beixiaoguo.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.beixiaoguo.domain.CoreCatalogRepository
import com.beixiaoguo.domain.WorkCard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun SearchInPlayerDialog(
    repository: CoreCatalogRepository,
    onSelect: (WorkCard) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var hot by remember { mutableStateOf<List<String>>(emptyList()) }
    var results by remember { mutableStateOf<List<WorkCard>>(emptyList()) }
    var message by remember { mutableStateOf("搜索作品后，可直接切换到目标剧集继续播放。") }
    var searching by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { hot = repository.hotSearch() }
    LaunchedEffect(query) {
        if (query.isBlank()) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(280L)
        suggestions = runCatching { repository.suggestions(query) }.getOrDefault(emptyList())
    }

    fun runSearch(value: String = query) {
        if (value.isBlank() || searching) return
        scope.launch {
            searching = true
            message = "正在搜索…"
            try {
                val found = repository.search(value)
                results = found
                message = if (found.isEmpty()) "没有找到结果，试试其他关键词。" else ""
            } catch (error: Throwable) {
                message = error.message ?: "搜索失败"
            } finally {
                searching = false
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("播中搜索") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("剧名或关键词") },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { runSearch() })
                    )
                    Spacer(Modifier.width(6.dp))
                    Button(enabled = query.isNotBlank() && !searching, onClick = { runSearch() }) {
                        Text(if (searching) "…" else "搜索")
                    }
                }
                if (suggestions.isNotEmpty()) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        suggestions.take(3).forEach { suggestion ->
                            TextButton(onClick = { query = suggestion; runSearch(suggestion) }) {
                                Text(suggestion, maxLines = 1)
                            }
                        }
                    }
                }
                if (message.isNotBlank()) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (results.isNotEmpty()) {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(results, key = { it.hardKey }) { card ->
                            TextButton(onClick = { onSelect(card) }, modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth()) {
                                    Text(card.title, style = MaterialTheme.typography.titleSmall)
                                    if (card.description.isNotBlank()) {
                                        Text(card.description, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                                    }
                                }
                            }
                        }
                    }
                } else if (hot.isNotEmpty()) {
                    Text("热门搜索", style = MaterialTheme.typography.titleSmall)
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 150.dp)) {
                        items(hot.take(10)) { value ->
                            TextButton(onClick = { query = value; runSearch(value) }) {
                                Text(value, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}
