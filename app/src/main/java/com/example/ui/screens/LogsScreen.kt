package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.logging.LogCategory
import com.example.logging.LogEntry
import com.example.ui.theme.DroidCtlThemeTokens
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun LogsScreen(
    logs: List<LogEntry>,
    logFilePath: String,
    onClearLogs: () -> Unit
) {
    val ext = DroidCtlThemeTokens.extended
    val clipboard = LocalClipboardManager.current
    var selectedFilter by remember { mutableStateOf<LogCategory?>(null) }
    var searchQuery by remember { mutableStateOf("") }

    val filtered = remember(logs, selectedFilter, searchQuery) {
        logs.asReversed().filter { entry ->
            (selectedFilter == null || entry.category == selectedFilter) &&
                (searchQuery.isBlank() || entry.message.contains(searchQuery, ignoreCase = true))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "滚动运行日志",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "$logFilePath（单文件上限 5MB，敏感信息已脱敏）",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row {
                IconButton(
                    onClick = {
                        val text = filtered.asReversed().joinToString("\n") { it.formatLine() }
                        clipboard.setText(AnnotatedString(text))
                    },
                    modifier = Modifier.testTag("logs_copy_button")
                ) {
                    Icon(Icons.Filled.ContentCopy, contentDescription = "复制当前日志")
                }
                IconButton(
                    onClick = onClearLogs,
                    modifier = Modifier.testTag("logs_clear_button")
                ) {
                    Icon(Icons.Filled.DeleteSweep, contentDescription = "清空日志")
                }
            }
        }

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("搜索日志关键字...") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = "搜索日志") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("logs_search_input")
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = selectedFilter == null,
                onClick = { selectedFilter = null },
                label = { Text("全部（${logs.size}）") }
            )
            LogCategory.entries.forEach { cat ->
                FilterChip(
                    selected = selectedFilter == cat,
                    onClick = { selectedFilter = if (selectedFilter == cat) null else cat },
                    label = { Text(cat.localizedLabel()) }
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = ext.terminalSurface,
            border = BorderStroke(1.dp, ext.subtleBorder),
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            if (filtered.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "暂无匹配的日志记录。",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.bodySmall,
                        color = ext.terminalMuted
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { it.id }) { entry ->
                        val catColor = when (entry.category) {
                            LogCategory.ERROR -> MaterialTheme.colorScheme.error
                            LogCategory.TUNNEL -> ext.infoCyan
                            LogCategory.MCP -> ext.liveGreen
                            LogCategory.TOOL -> ext.warningAmber
                            LogCategory.SYSTEM -> ext.terminalMuted
                        }
                        Column {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = entry.timestamp,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ext.terminalMuted
                                )
                                Text(
                                    text = "[${entry.category.localizedLabel()}]",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = catColor
                                )
                            }
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = entry.message,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall,
                                color = ext.terminalText
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun LogCategory.localizedLabel(): String = when (this) {
    LogCategory.SYSTEM -> "系统"
    LogCategory.MCP -> "MCP"
    LogCategory.TUNNEL -> "隧道"
    LogCategory.TOOL -> "工具"
    LogCategory.ERROR -> "错误"
}
